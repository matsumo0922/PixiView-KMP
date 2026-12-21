package me.matsumo.fanbox.core.ui.ads

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.cash.paging.compose.LazyPagingItems
import app.cash.paging.compose.itemKey
import me.matsumo.fanbox.core.model.fanbox.Post

/** キー取得と描画に同じ表示位置を使い、広告枠ではページ取得を発生させない。 */
fun LazyGridScope.postsWithAds(
    posts: LazyPagingItems<Post>,
    hasPrivilege: Boolean,
    adKeyPrefix: String,
    content: @Composable (Post) -> Unit,
) {
    val slots = PostAdSlots(
        postCount = posts.itemCount,
        hasPrivilege = hasPrivilege,
    )

    items(
        count = slots.count,
        key = { index ->
            val postIndex = slots.postIndex(index)

            // ページ境界で同じ投稿が返る場合もキーを一意にする。
            if (postIndex == null) "$adKeyPrefix-$index" else posts.itemKey { "${it.id.value}-$postIndex" }(postIndex)
        },
    ) { index ->
        val postIndex = slots.postIndex(index)

        if (postIndex == null) {
            NativeAdView(
                modifier = Modifier.fillMaxSize(),
                key = "$adKeyPrefix-$index",
            )
        } else {
            posts[postIndex]?.let { content(it) }
        }
    }
}
