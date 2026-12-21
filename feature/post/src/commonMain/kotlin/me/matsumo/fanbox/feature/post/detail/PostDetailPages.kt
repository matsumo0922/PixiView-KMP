package me.matsumo.fanbox.feature.post.detail

import me.matsumo.fanbox.core.model.fanbox.PostId

/** 遷移先の投稿が取得済みの範囲にない場合は、その投稿だけを表示する。 */
internal class PostDetailPages(snapshot: List<PostId?>, postId: PostId) {
    private val index = snapshot.indexOf(postId)

    val isStandalone = index < 0
    val items = if (isStandalone) listOf(postId) else snapshot
    val initialPage = if (isStandalone) 0 else index
}
