package me.matsumo.fanbox.core.repository

import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.category.PostsLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.logs.logger.visits
import me.matsumo.fanbox.core.model.fanbox.CommentId
import me.matsumo.fanbox.core.model.fanbox.PostId

/** API の内部再試行を含む操作の終端で、開始時の画面と成否だけを記録する。 */
internal class PostAction(
    private val postId: PostId,
    private val comment: CommentId? = null,
    private val parent: CommentId? = null,
    private val root: CommentId? = null,
) {
    private val origin = visits.route

    suspend fun like(request: suspend () -> Unit) = record(request) {
        PostsLog.like(
            postId = postId.value,
            isSuccess = it,
            referrer = origin,
        )
    }

    suspend fun likeComment(request: suspend () -> Unit) = record(request) {
        PostsLog.likeComment(
            postId = postId.value,
            commentId = comment?.value.orEmpty(),
            isSuccess = it,
            referrer = origin,
        )
    }

    suspend fun deleteComment(request: suspend () -> Unit) = record(request) {
        PostsLog.deleteComment(
            postId = postId.value,
            commentId = comment?.value.orEmpty(),
            isSuccess = it,
            referrer = origin,
        )
    }

    suspend fun comment(request: suspend () -> Unit) = record(request) {
        PostsLog.comment(
            postId = postId.value,
            parentCommentId = parent?.value.orEmpty(),
            rootCommentId = root?.value.orEmpty(),
            isSuccess = it,
            referrer = origin,
        )
    }
}

private suspend fun record(request: suspend () -> Unit, event: (Boolean) -> PostsLog) {
    val result = suspendRunCatching { request() }

    event(result.isSuccess).send()

    result.getOrThrow()
}
