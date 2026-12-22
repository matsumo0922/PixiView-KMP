package me.matsumo.fanbox

import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.datastore.NewContentCheckDataStore
import me.matsumo.fanbox.core.datastore.SettingDataStore
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.ui.permission.IosNotificationPermission
import me.matsumo.fanbox.feature.service.CheckOutcome
import me.matsumo.fanbox.feature.service.NewContentChecker
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.component.inject
import kotlin.time.Duration.Companion.seconds

/** メインスレッドで操作する OS の予約と権限の窓口。 */
interface RefreshBridge {
    fun requestPermission()
    fun updatePreferences(posts: Boolean, messages: Boolean)
    fun logout()
    fun updateInterval(hours: Int)
}

/** 設定変更と確認処理を分離し、画面のない起動でも保存済みの値を読む。 */
object NotificationRuntime : KoinComponent {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settings by inject<SettingDataStore>()
    private val records by inject<NewContentCheckDataStore>()
    private var bridge: RefreshBridge? = null
    private var observer: Job? = null
    private var running: Job? = null

    fun install(platform: RefreshBridge) {
        bridge = platform
        IosNotificationPermission.requestAuthorization = platform::requestPermission
    }

    fun requested(settings: Boolean) = IosNotificationPermission.requested(settings)

    fun permission(
        granted: Boolean,
        denied: Boolean,
        completed: Boolean,
    ) {
        IosNotificationPermission.update(
            allowed = granted,
            refused = denied,
        )

        if (completed) IosNotificationPermission.complete()
    }

    internal fun login() {
        if (observer?.isActive == true) return

        observer = scope.launch {
            settings.notificationSettings
                .map(::preferences)
                .distinctUntilChanged()
                .retryWhen { _, _ ->
                    Napier.w { "Notification preferences unavailable" }
                    delay(5.seconds)
                    true
                }
                .collect { (posts, messages) ->
                    bridge?.updatePreferences(
                        posts = posts,
                        messages = messages,
                    )
                }
        }
    }

    private fun preferences(setting: Setting): Pair<Boolean, Boolean> {
        val posts = !setting.isTestUser && setting.isNewPostNotificationEnabled
        val messages = !setting.isTestUser && setting.isNewMessageNotificationEnabled

        return posts to messages
    }

    internal fun logout() {
        observer?.cancel()
        observer = null
        bridge?.logout()
    }

    fun clear(posts: Boolean, messages: Boolean) {
        scope.launch {
            try {
                if (posts) records.clearLastSeenCreatedAt(NewContentType.POST)
                if (messages) records.clearLastSeenCreatedAt(NewContentType.MESSAGE)
            } catch (failure: Exception) {
                Napier.w { "Failed to reset notification records: ${failure::class.simpleName}" }
            }
        }
    }

    fun start(publisher: NoticePublisher, completion: (Boolean) -> Unit) {
        cancel()

        running = scope.launch {
            val success = try {
                perform(publisher)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Napier.w { "New content check unavailable: ${failure::class.simpleName}" }
                false
            }

            completion(success)
        }
    }

    private suspend fun perform(publisher: NoticePublisher): Boolean {
        val checker = get<NewContentChecker>()
        val notifier = IosNewContentNotifier(publisher)
        val result = checker.check(notifier) { hours -> bridge?.updateInterval(hours) }

        Napier.i { "New content check result=$result" }

        return result != CheckOutcome.FAILED
    }

    fun cancel() {
        running?.cancel()
        running = null
    }
}
