package me.matsumo.fanbox.core.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** ビューアの表示中や画面の復元時にも、タップ時の記事の画像表示条件を維持する。 */
@Immutable
@Serializable
data class ArticleImageOptions(
    val isAutoImagePreview: Boolean = false,
    val hideImageBlocks: Boolean = false,
)
