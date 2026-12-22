package me.matsumo.fanbox.feature.post.image

import me.matsumo.fanbox.core.model.ArticleImageOptions
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body.Article.Block
import me.matsumo.fanbox.core.model.fanbox.PostDetail.FileItem
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.PostItemId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 本文のプレビュー順、タップ位置、一括保存の対象を検証する。 */
class ViewerImagesTest {
    private val enabled = ArticleImageOptions(isAutoImagePreview = true)
    private val disabled = ArticleImageOptions(isAutoImagePreview = false)
    private val photo = ImageItem(
        id = PostItemId("photo"),
        postId = PostId("post"),
        extension = "jpg",
        originalUrl = "https://example.org/photo.jpg",
        thumbnailUrl = "https://example.org/thumb.jpg",
        aspectRatio = 1f,
    )
    private val file = FileItem(
        id = PostItemId("file"),
        postId = photo.postId,
        name = "file",
        extension = "PNG",
        size = 10,
        url = "https://example.org/file.PNG",
    )
    private val preview = requireNotNull(file.asImageItem())
    private val archive = file.copy(extension = "zip")
    private val last = photo.copy(id = PostItemId("last"))
    private val mixed = Body.Article(
        blocks = listOf(
            Block.Image(photo),
            Block.File(archive),
            Block.File(file),
            Block.Image(last),
        ),
    )

    @Test
    fun imageOnly() {
        val article = Body.Article(
            blocks = listOf(Block.Image(photo)),
        )

        assertEquals(listOf(photo), article.viewerImages(enabled))
        assertEquals(0, article.viewerIndex(photo, enabled))
    }

    @Test
    fun fileOnly() {
        val article = Body.Article(
            blocks = listOf(Block.File(file)),
        )

        assertEquals(listOf(preview), article.viewerImages(enabled))
        assertEquals(0, article.viewerIndex(preview, enabled))
        assertEquals(emptyList(), article.viewerImages(disabled))
        assertNull(article.viewerIndex(preview, disabled))
    }

    @Test
    fun followsBlockOrderWithoutChangingBulkDownloads() {
        assertEquals(listOf(photo, preview, last), mixed.viewerImages(enabled))
        assertEquals(1, mixed.viewerIndex(preview, enabled))
        assertEquals(2, mixed.viewerIndex(last, enabled))
        assertEquals(listOf(photo, last), mixed.imageItems)
        assertEquals(listOf(archive, file), mixed.fileItems)
    }

    @Test
    fun disabledPreviewDoesNotShiftLaterImages() {
        assertEquals(listOf(photo, last), mixed.viewerImages(disabled))
        assertEquals(1, mixed.viewerIndex(last, disabled))
        assertNull(mixed.viewerIndex(preview, disabled))
    }

    @Test
    fun hiddenImagesStayHiddenWhenOpeningFilePreview() {
        val hidden = enabled.copy(hideImageBlocks = true)

        assertEquals(listOf(preview), mixed.viewerImages(hidden))
        assertNull(mixed.viewerIndex(photo, hidden))
    }

    @Test
    fun missingItemHasNoIndex() {
        val missing = photo.copy(id = PostItemId("missing"))

        assertNull(mixed.viewerIndex(missing, enabled))
    }

    @Test
    fun nonArticlePostsKeepTheirImageLists() {
        val images = Body.Image(
            text = "",
            images = listOf(photo),
        )
        val files = Body.File(
            text = "",
            files = listOf(file, archive),
        )

        assertEquals(images.imageItems, images.viewerImages(enabled))
        assertEquals(files.imageItems, files.viewerImages(disabled))
    }
}
