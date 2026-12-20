package me.matsumo.fanbox.feature.service

import io.github.aakira.napier.Napier
import me.matsumo.fanbox.core.common.util.recordException
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.model.NewContentCheckPrecondition
import me.matsumo.fanbox.core.model.NewContentDetection
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.detectNewMessages
import me.matsumo.fanbox.core.model.detectNewPosts
import me.matsumo.fanbox.core.model.fanbox.CreatorId
import me.matsumo.fanbox.core.model.fanbox.NewsLetter
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.resolveNewContentCheckConfig
import me.matsumo.fanbox.core.model.resolveNewContentCheckPrecondition
import me.matsumo.fanbox.core.model.resolveNewPostNotificationContent
import me.matsumo.fanbox.core.repository.paging.filterHomePosts
import kotlin.time.Clock
import kotlin.time.Instant

/** 画面の購読に依存しない保存設定、通知の記録と計測。 */
internal interface NewContentCheckState {
    suspend fun generation(type: NewContentType): Int
    suspend fun loadSetting(): Setting
    fun configure(setting: Setting)
    suspend fun hasSession(): Boolean
    suspend fun clear(type: NewContentType)
    suspend fun lastSeen(type: NewContentType): Instant?
    suspend fun save(
        type: NewContentType,
        timestamp: Instant,
        generation: Int,
    )

    fun logShown(type: NewContentType, count: Int)
}

/** 新着確認で利用する背景取得とブロック設定。 */
internal interface NewContentSource {
    suspend fun metadata(): Map<String, String>
    suspend fun posts(): List<Post>
    suspend fun messages(): List<NewsLetter>
    suspend fun blockedCreators(): Set<CreatorId>
}

/** 保存済みの設定とセッションを確認し、投稿とメッセージの新着を種別ごとに通知する。 */
class NewContentChecker internal constructor(
    private val state: NewContentCheckState,
    sourceProvider: () -> NewContentSource,
    private val reportFailure: (Throwable) -> Unit = ::recordException,
    private val clock: Clock = Clock.System,
) {
    // Repository の生成で guest のロードが始まるため、通信前の判定では解決しない。
    private val source by lazy(sourceProvider)

    suspend fun check(notifier: NewContentNotifier, updateInterval: suspend (Int) -> Unit) {
        // 確認中に設定が無効化されたときに記録を書き戻さないよう、最初に世代を控える。
        val generations = NewContentType.entries.associateWith { state.generation(it) }
        val setting = state.loadSetting()

        // Cookie の移行処理もログを送信する。
        state.configure(setting)

        val ready = readyTypes(setting, notifier)

        if (ready.isEmpty()) return

        val config = resolveNewContentCheckConfig(
            metadata = source.metadata(),
        )
        val enabled = ready.filter { type ->
            when (type) {
                NewContentType.POST -> config.isPostCheckEnabled
                NewContentType.MESSAGE -> config.isMessageCheckEnabled
            }
        }

        if (enabled.isEmpty()) return

        updateInterval(config.intervalHours)

        for (type in enabled) {
            val generation = generations.getValue(type)

            suspendRunCatching(reportFailure) {
                when (type) {
                    NewContentType.POST -> checkPosts(
                        setting = setting,
                        generation = generation,
                        notifier = notifier,
                    )

                    NewContentType.MESSAGE -> checkMessages(generation, notifier)
                }
            }.onFailure { failure ->
                Napier.w(failure) { "Failed to check new contents. type=$type" }
            }
        }
    }

    private suspend fun readyTypes(setting: Setting, notifier: NewContentNotifier): List<NewContentType> {
        val hasSession = state.hasSession()

        return NewContentType.entries.filter { type ->
            isReady(
                type = type,
                setting = setting,
                canNotify = notifier.canNotify(type),
                hasSession = hasSession,
            )
        }
    }

    private suspend fun isReady(
        type: NewContentType,
        setting: Setting,
        canNotify: Boolean,
        hasSession: Boolean,
    ): Boolean {
        val enabled = when (type) {
            NewContentType.POST -> setting.isNewPostNotificationEnabled
            NewContentType.MESSAGE -> setting.isNewMessageNotificationEnabled
        }
        val condition = resolveNewContentCheckPrecondition(
            isNotificationEnabled = enabled,
            isTestUser = setting.isTestUser,
            canNotify = canNotify,
            hasStoredSession = hasSession,
        )

        if (condition == NewContentCheckPrecondition.CLEAR_RECORD_AND_SKIP) state.clear(type)

        return condition == NewContentCheckPrecondition.PROCEED
    }

    private suspend fun checkPosts(
        setting: Setting,
        generation: Int,
        notifier: NewContentNotifier,
    ) {
        val posts = suspendRunCatching(reportFailure) { source.posts() }.getOrElse { failure ->
            Napier.w(failure) { "Failed to fetch home posts for the new post check." }

            return
        }
        val filtered = filterHomePosts(
            posts = posts,
            isHideRestricted = setting.isHideRestricted,
            blockedCreators = source.blockedCreators(),
        )
        val detection = detectNewPosts(
            posts = filtered,
            lastSeenPublishedAt = state.lastSeen(NewContentType.POST),
        )

        deliver(
            type = NewContentType.POST,
            detection = detection,
            generation = generation,
            show = { post, silent ->
                val content = resolveNewPostNotificationContent(post, setting.isHideAdultContentsInNotification)

                post.id.takeIf { notifier.showPost(content, silent) }
            },
            summary = notifier::showPostSummary,
        )
    }

    private suspend fun checkMessages(generation: Int, notifier: NewContentNotifier) {
        // メッセージがない初回も、取得中に届く分を次回検出できるよう取得前の時刻を記録する。
        val checkedAt = clock.now()
        val messages = suspendRunCatching(reportFailure) { source.messages() }.getOrElse { failure ->
            Napier.w(failure) { "Failed to fetch messages for the new message check." }

            return
        }
        val detection = detectNewMessages(
            messages = messages,
            lastSeenCreatedAt = state.lastSeen(NewContentType.MESSAGE),
            blockedCreatorIds = source.blockedCreators(),
            checkedAt = checkedAt,
        )

        deliver(
            type = NewContentType.MESSAGE,
            detection = detection,
            generation = generation,
            show = { message, silent -> message.id.takeIf { notifier.showMessage(message, silent) } },
            summary = notifier::showMessageSummary,
        )
    }

    private suspend fun <T, Id : Any> deliver(
        type: NewContentType,
        detection: NewContentDetection<T>,
        generation: Int,
        show: suspend (T, Boolean) -> Id?,
        summary: suspend (List<Id>) -> Unit,
    ) {
        val timestamp = when (detection) {
            NewContentDetection.NotFound -> return
            is NewContentDetection.FirstCheck -> detection.latestCreatedAt
            is NewContentDetection.Found -> detection.latestCreatedAt
        }
        val contents = (detection as? NewContentDetection.Found)?.newContents.orEmpty()
        val shown = contents.mapIndexedNotNull { index, item ->
            val isSilent = index > 0

            show(item, isSilent)
        }

        // 表示途中で中断したときは次回も対象にする。既読などで対象が空でも記録は進める。
        state.save(
            type = type,
            timestamp = timestamp,
            generation = generation,
        )

        if (shown.isEmpty()) return

        summary(shown)
        state.logShown(type, shown.size)
    }
}
