package me.matsumo.fanbox.feature.post.gif

import coil3.decode.Decoder
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
import me.matsumo.fanbox.core.ui.extensition.Platform
import kotlin.time.Duration

/** 再生中の表示だけが所有する GIF。停止時は現在の画像を保持する。 */
internal interface GifPlayback {
    suspend fun play(elapsed: Duration)
    fun release()
}

/** リクエスト単位で指定する GIF デコーダー。標準の処理を使う場合は null。 */
internal expect val gifDecoderFactory: Decoder.Factory?

private val ImageItem.isGif: Boolean get() = extension.equals("gif", ignoreCase = true)

internal fun ImageItem.shouldAnimateGif(platform: Platform): Boolean = platform == Platform.IOS && isGif

/** iOS の GIF の隣接ページにはサムネイルだけを使い、原寸と同一なら読み込みを保留する。 */
internal fun ImageItem.previewUrl(
    platform: Platform,
    isViewer: Boolean,
    isSettledPage: Boolean,
): String? {
    if (!isSettledPage && shouldAnimateGif(platform)) {
        return thumbnailUrl.takeUnless { url -> url == originalUrl }
    }

    val isDetailGif = !isViewer && isGif

    return if (isDetailGif || shouldAnimateGif(platform)) originalUrl else thumbnailUrl
}

internal fun canPlayGif(
    isResumed: Boolean,
    isVisible: Boolean,
    isSettledPage: Boolean,
    isScrolling: Boolean,
): Boolean = isResumed && isVisible && isSettledPage && !isScrolling
