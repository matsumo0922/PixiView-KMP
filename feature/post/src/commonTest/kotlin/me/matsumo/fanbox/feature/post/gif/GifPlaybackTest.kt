package me.matsumo.fanbox.feature.post.gif

import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.PostItemId
import me.matsumo.fanbox.core.ui.extensition.Platform
import kotlin.test.Test
import kotlin.test.assertEquals

/** 投稿詳細と画像ビューアの URL 選択と再生条件を検証する。 */
class GifPlaybackTest {
    private val gif = ImageItem(
        id = PostItemId("image"),
        postId = PostId("post"),
        extension = "GiF",
        originalUrl = "original",
        thumbnailUrl = "thumbnail",
        aspectRatio = 1f,
    )

    @Test
    fun onlyIosUsesOriginalGifInViewer() {
        assertEquals(
            expected = "original",
            actual = gif.previewUrl(Platform.IOS, true),
        )
        assertEquals(
            expected = "thumbnail",
            actual = gif.previewUrl(Platform.Android, true),
        )
    }

    @Test
    fun detailUsesOriginalGifAndOtherFormatsUseThumbnail() {
        val photo = gif.copy(extension = "jpg")

        for (platform in listOf(Platform.IOS, Platform.Android)) {
            assertEquals(
                expected = "original",
                actual = gif.previewUrl(platform, false),
            )
            assertEquals(
                expected = "thumbnail",
                actual = photo.previewUrl(platform, false),
            )
            assertEquals(
                expected = "thumbnail",
                actual = photo.previewUrl(platform, true),
            )
        }
    }

    @Test
    fun requiresAllPlaybackConditions() {
        for (bits in 0..15) {
            val actual = canPlayGif(
                isResumed = bits and 1 != 0,
                isVisible = bits and 2 != 0,
                isSettledPage = bits and 4 != 0,
                isScrolling = bits and 8 != 0,
            )

            assertEquals(
                expected = bits == 7,
                actual = actual,
            )
        }
    }
}
