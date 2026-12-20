package me.matsumo.fanbox.feature.service

import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.NewPostNotificationContent
import me.matsumo.fanbox.core.model.fanbox.NewsLetter
import me.matsumo.fanbox.core.model.fanbox.NewsLetterId
import me.matsumo.fanbox.core.model.fanbox.PostId

/** 新着を通知する。個別通知は発行に成功したときに true を返し、まとめる対象を決める。 */
interface NewContentNotifier {
    suspend fun canNotify(type: NewContentType): Boolean
    suspend fun showPost(content: NewPostNotificationContent, isSilent: Boolean): Boolean
    suspend fun showMessage(message: NewsLetter, isSilent: Boolean): Boolean
    suspend fun showPostSummary(ids: List<PostId>)
    suspend fun showMessageSummary(ids: List<NewsLetterId>)
}
