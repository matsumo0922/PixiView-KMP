package me.matsumo.fanbox.feature.service

import android.content.Context
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.NewPostNotificationContent
import me.matsumo.fanbox.core.model.fanbox.NewsLetter
import me.matsumo.fanbox.core.model.fanbox.NewsLetterId
import me.matsumo.fanbox.core.model.fanbox.PostId

/** 投稿とメッセージのチャンネルごとに通知を組み立て、発行直前にも権限を確認する。 */
internal class AndroidNewContentNotifier(context: Context) : NewContentNotifier {
    private val posts = NewPostNotifier(context)
    private val messages = NewMessageNotifier(context)

    override suspend fun canNotify(type: NewContentType): Boolean = when (type) {
        NewContentType.POST -> posts.canNotify()
        NewContentType.MESSAGE -> messages.canNotify()
    }

    override suspend fun showPost(content: NewPostNotificationContent, isSilent: Boolean): Boolean {
        val notification = posts.build(content, isSilent)

        return posts.show(content.postId, notification)
    }

    override suspend fun showMessage(message: NewsLetter, isSilent: Boolean): Boolean {
        val notification = messages.build(message, isSilent)

        return messages.show(message.id, notification)
    }

    override suspend fun showPostSummary(ids: List<PostId>) = posts.showSummary(ids)
    override suspend fun showMessageSummary(ids: List<NewsLetterId>) = messages.showSummary(ids)
}
