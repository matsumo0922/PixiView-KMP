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

/** 設定や権限による見送りと、種別ごとに捕捉した処理失敗を区別する。 */
enum class CheckOutcome {
    COMPLETED,
    SKIPPED,
    FAILED,
}

/** 画面の購読に依存しない保存設定、通知の記録と計測。 */
internal interface NewContentCheckState {
    /** 背景起動で資格情報を確認できない場合、権限判定による記録の消去も保留する。 */
    val keepRecordsWithoutSession: Boolean get() = false

    suspend fun generation(type: NewContentType): Int
    suspend fun loadSetting(): Setting
    suspend fun configure(setting: Setting)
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

/**
 * 画面を一度も開いていないプロセスでも、保存済みの設定とセッションを使って新着を確認する。
 *
 * 投稿とメッセージは、利用者の設定、通知の可否、遠隔設定、取得の失敗を独立に扱う。
 * 一方の取得や通知に失敗しても他方の確認を続け、失敗した処理は再試行しない。
 *
 * どちらも通知できない場合や保存済みのセッションがない場合は、guest のロードを含めて通信しない。
 * FANBOX から取得するのはホームの先頭 1 ページ、通知側が取得する投稿のサムネイル、メッセージ一覧に限る。
 */
class NewContentChecker internal constructor(
    private val state: NewContentCheckState,
    sourceProvider: () -> NewContentSource,
    private val reportFailure: (Throwable) -> Unit = ::recordException,
    private val clock: Clock = Clock.System,
) {
    // Repository の生成で guest のロードが始まるため、通信前の判定では解決しない。
    private val source by lazy(sourceProvider)

    suspend fun check(notifier: NewContentNotifier, updateInterval: suspend (Int) -> Unit): CheckOutcome {
        // 確認中に設定が無効化されたときに記録を書き戻さないよう、最初に世代を控える。
        val generations = NewContentType.entries.associateWith { state.generation(it) }

        // 購読のない SettingRepository.setting は既定値を返すため、保存済みの設定を直接読む。
        val setting = state.loadSetting()

        // Cookie の移行処理もログを送信する。
        state.configure(setting)

        val ready = readyTypes(setting, notifier)

        if (ready.isEmpty()) return CheckOutcome.SKIPPED

        val config = resolveNewContentCheckConfig(
            metadata = source.metadata(),
        )
        val enabled = ready.filter { type ->
            when (type) {
                NewContentType.POST -> config.isPostCheckEnabled
                NewContentType.MESSAGE -> config.isMessageCheckEnabled
            }
        }

        if (enabled.isEmpty()) return CheckOutcome.SKIPPED

        updateInterval(config.intervalHours)

        // 一方の失敗で他方の確認を止めないよう、種別ごとに例外を処理する。
        val results = enabled.map { type ->
            checkType(
                type = type,
                setting = setting,
                generation = generations.getValue(type),
                notifier = notifier,
            )
        }

        return if (results.all { it }) CheckOutcome.COMPLETED else CheckOutcome.FAILED
    }

    private suspend fun checkType(
        type: NewContentType,
        setting: Setting,
        generation: Int,
        notifier: NewContentNotifier,
    ): Boolean = suspendRunCatching(reportFailure) {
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
    }.getOrDefault(false)

    private suspend fun readyTypes(setting: Setting, notifier: NewContentNotifier): List<NewContentType> {
        val hasSession = state.hasSession()

        if (!hasSession && state.keepRecordsWithoutSession) return emptyList()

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
    ): Boolean {
        // 401 を含む取得失敗時は投稿を通知せず、画面にも認証切れを伝えない。
        val posts = suspendRunCatching(reportFailure) { source.posts() }.getOrElse { failure ->
            Napier.w(failure) { "Failed to fetch home posts for the new post check." }

            return false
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

        return true
    }

    private suspend fun checkMessages(generation: Int, notifier: NewContentNotifier): Boolean {
        // メッセージがない初回も、取得中に届く分を次回検出できるよう取得前の時刻を記録する。
        val checkedAt = clock.now()

        // 401 を含む取得失敗時はメッセージを通知せず、画面にも認証切れを伝えない。
        val messages = suspendRunCatching(reportFailure) { source.messages() }.getOrElse { failure ->
            Napier.w(failure) { "Failed to fetch messages for the new message check." }

            return false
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

        return true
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

        // 新着の件数だけ音や振動が発生しないよう、新しい順に表示して種別ごとの先頭 1 件だけ鳴らす。
        val shown = contents.mapIndexedNotNull { index, item ->
            val isSilent = index > 0

            show(item, isSilent)
        }

        // 全件の表示後に記録する。中断時は次回に全件を表示し直し、同じ ID の通知を置き換えて重複を防ぐ。
        // 既読などで対象が空でも記録は進める。設定 OFF で記録が消えると世代が変わるため、
        // 再び ON にした際に初回として扱えるよう、世代が一致するときだけ保存する。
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
