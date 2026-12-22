package me.matsumo.fanbox.feature.post.image

import me.matsumo.fanbox.core.model.ArticleImageOptions
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body.Article.Block
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem

/** 記事の本文でプレビューする画像を返す。 */
internal fun Block.previewImage(options: ArticleImageOptions): ImageItem? = when (this) {
    is Block.Image -> if (options.hideImageBlocks) null else item
    is Block.File -> if (options.isAutoImagePreview) item.asImageItem() else null
    else -> null
}

/** 記事は本文の表示順に画像を集める。一括保存には [Body.imageItems] を使用する。 */
internal fun Body.viewerImages(options: ArticleImageOptions): List<ImageItem> = when (this) {
    is Body.Article -> blocks.mapNotNull { it.previewImage(options) }
    else -> imageItems
}

internal fun Body.viewerIndex(item: ImageItem, options: ArticleImageOptions): Int? = viewerImages(options)
    .indexOf(item)
    .takeIf { it >= 0 }
