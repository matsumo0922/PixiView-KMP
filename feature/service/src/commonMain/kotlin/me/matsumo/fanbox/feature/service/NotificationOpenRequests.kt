package me.matsumo.fanbox.feature.service

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** 新着の通知のタップで開く画面。 */
sealed interface NotificationOpenRequest {

    /** 新着投稿の通知のタップで開く、投稿詳細の [url]。 */
    data class PostDetail(val url: String) : NotificationOpenRequest

    /** 新着メッセージの通知のタップで開く、ライブラリの「メッセージ」タブ。 */
    data object LibraryMessage : NotificationOpenRequest
}

/**
 * 新着の通知のタップで届いた、画面を開く要求。
 *
 * プロセスが終了した後のタップでは、画面を組み立てる前に要求 が届く。
 * 画面が受け取れるようになるまで要求を失わないよう、プロセスで保持する。
 */
object NotificationOpenRequests {
    private val channel = Channel<NotificationOpenRequest>(Channel.CONFLATED)

    /** 受け取られていない要求。要求は 1 回だけ受け取れる。 */
    val requests: Flow<NotificationOpenRequest> = channel.receiveAsFlow()

    fun send(request: NotificationOpenRequest) {
        channel.trySend(request)
    }
}

/** 投稿者 ID がない場合は通知のタップでアプリだけを開く。 */
fun notificationPostUrl(creatorId: String?, postId: String): String? = creatorId?.let {
    "https://www.fanbox.cc/@$it/posts/$postId"
}
