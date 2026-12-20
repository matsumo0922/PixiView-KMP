package me.matsumo.fanbox

import kotlinx.coroutines.suspendCancellableCoroutine
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.NewPostNotificationContent
import me.matsumo.fanbox.core.model.fanbox.NewsLetter
import me.matsumo.fanbox.core.model.fanbox.NewsLetterId
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.notify_new_message_title
import me.matsumo.fanbox.core.resources.notify_new_post_title
import me.matsumo.fanbox.feature.service.NewContentNotifier
import org.jetbrains.compose.resources.getString
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 通知センターに渡す単体通知。表示用の文言と遷移に必要な ID を分離する。 */
class LocalNotice(
    val kind: String,
    val identifier: String,
    val creatorId: String?,
    val title: String,
    val body: String,
    val thumbnail: String?,
    val silent: Boolean,
)

/** Swift が非同期に取得した今回の権限と、OS の受付結果を渡す。 */
interface NoticePublisher {
    val authorized: Boolean

    fun publish(notice: LocalNotice, completion: (Boolean) -> Unit)
}

/** iOS のグループ表示は threadIdentifier に任せ、親通知は発行しない。 */
internal class IosNewContentNotifier(private val publisher: NoticePublisher) : NewContentNotifier {
    override suspend fun canNotify(type: NewContentType) = publisher.authorized

    override suspend fun showPost(content: NewPostNotificationContent, isSilent: Boolean): Boolean {
        val visible = content as? NewPostNotificationContent.Visible
        val notice = LocalNotice(
            kind = "post",
            identifier = content.postId.value,
            creatorId = content.creatorId?.value,
            title = getString(
                Res.string.notify_new_post_title,
                content.creatorName,
            ),
            body = visible?.title.orEmpty(),
            thumbnail = visible?.thumbnailUrl,
            silent = isSilent,
        )

        return send(notice)
    }

    override suspend fun showMessage(message: NewsLetter, isSilent: Boolean): Boolean {
        val notice = LocalNotice(
            kind = "message",
            identifier = message.id.value,
            creatorId = null,
            title = getString(
                Res.string.notify_new_message_title,
                message.creator.user?.name.orEmpty(),
            ),
            body = message.body,
            thumbnail = null,
            silent = isSilent,
        )

        return send(notice)
    }

    private suspend fun send(notice: LocalNotice): Boolean = suspendCancellableCoroutine { continuation ->
        publisher.publish(notice) { accepted ->
            // false を返すと確認記録が進むため、OS の受付失敗は種別ごとの失敗として扱う。
            if (accepted) {
                continuation.resume(true)
            } else {
                continuation.resumeWithException(
                    exception = IllegalStateException("Notification was not accepted"),
                )
            }
        }
    }

    override suspend fun showPostSummary(ids: List<PostId>) = Unit

    override suspend fun showMessageSummary(ids: List<NewsLetterId>) = Unit
}
