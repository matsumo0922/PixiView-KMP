package me.matsumo.fanbox.feature.post.gif

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
import me.matsumo.fanbox.core.ui.extensition.currentPlatform
import me.matsumo.fanbox.core.ui.extensition.fanboxHeader
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** ページの移動中と隣接ページでの GIF 再生を制御する。 */
@Immutable
internal data class GifPage(val isSettledPage: Boolean, val isScrolling: Boolean)

internal val LocalGifPage = compositionLocalOf { GifPage(isSettledPage = true, isScrolling = false) }
internal val LocalGifList = compositionLocalOf<LazyListState?> { null }

@Composable
internal fun PostImagePreview(
    item: ImageItem,
    isViewer: Boolean,
    loading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    page: GifPage = LocalGifPage.current,
    onAspectRatio: (Float) -> Unit = {},
) {
    val isAnimated = item.shouldAnimateGif(currentPlatform)
    var hasFailed by rememberSaveable(item.id.value, item.originalUrl) { mutableStateOf(false) }
    var isVisible by remember(item.id) { mutableStateOf(false) }
    val hasNoThumbnail = hasFailed && item.originalUrl == item.thumbnailUrl
    val url = if (hasFailed) {
        item.thumbnailUrl
    } else {
        item.previewUrl(
            platform = currentPlatform,
            isViewer = isViewer,
            isSettledPage = page.isSettledPage,
        )
    }

    val position = if (isAnimated) {
        rememberSaveable(
            item.id.value,
            item.originalUrl,
            saver = GifPosition.saver,
        ) { GifPosition(Duration.ZERO) }
    } else {
        null
    }

    if (hasNoThumbnail) {
        // 添付ファイルは原寸とサムネイルが同じ URL なので、失敗した原寸を再度デコードしない。
        Box(
            modifier = modifier.aspectRatio(item.aspectRatio),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.BrokenImage,
                contentDescription = null,
            )
        }
    } else if (url == null) {
        // 同じ URL がサムネイルにも使われる添付ファイルを含め、隣のページは原寸を取得しない。
        Box(
            modifier = modifier.aspectRatio(item.aspectRatio),
        )
    } else {
        val shouldAnimate = isAnimated && page.isSettledPage && !hasFailed
        val request = previewRequest(
            url = url,
            isViewer = isViewer,
            isAnimated = shouldAnimate,
        )

        SubcomposeAsyncImage(
            modifier = if (shouldAnimate) {
                modifier.onVisibilityChanged(minFractionVisible = 0f) { visible -> isVisible = visible }
            } else {
                modifier
            },
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            loading = { loading() },
            onSuccess = { state ->
                val image = state.result.image

                onAspectRatio(image.width.toFloat() / image.height)
            },
            onError = { if (shouldAnimate) hasFailed = true },
            success = { state ->
                val playback = state.result.image as? GifPlayback

                if (playback != null && position != null) {
                    GifPlaybackEffect(
                        playback = playback,
                        isVisible = isVisible,
                        page = page,
                        position = position,
                        onFailure = { hasFailed = true },
                    )
                }

                SubcomposeAsyncImageContent()
            },
        )
    }
}

@Composable
private fun previewRequest(
    url: String,
    isViewer: Boolean,
    isAnimated: Boolean,
): ImageRequest {
    val builder = ImageRequest.Builder(LocalPlatformContext.current)
        .fanboxHeader()
        .data(url)

    if (!isViewer) builder.size(Size.ORIGINAL)

    if (isAnimated) {
        // 同じ URL で保存した静止画がデコーダーより先に返らないようにする。
        builder.decoderFactory(requireNotNull(gifDecoderFactory))
        builder.memoryCachePolicy(CachePolicy.DISABLED)
        builder.crossfade(false)
    }

    return builder.build()
}

@Composable
private fun GifPlaybackEffect(
    playback: GifPlayback,
    isVisible: Boolean,
    page: GifPage,
    position: GifPosition,
    onFailure: () -> Unit,
) {
    val latestFailure by rememberUpdatedState(onFailure)
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val isScrolling = page.isScrolling || LocalGifList.current?.isScrollInProgress == true
    val shouldPlay = canPlayGif(
        isResumed = lifecycle == Lifecycle.State.RESUMED,
        isVisible = isVisible,
        isSettledPage = page.isSettledPage,
        isScrolling = isScrolling,
    )

    DisposableEffect(playback) {
        onDispose { playback.release() }
    }

    if (shouldPlay) {
        DisposableEffect(playback, position) {
            position.start()
            onDispose { position.pause() }
        }

        LaunchedEffect(playback, position) {
            suspendRunCatching { playback.play(position.elapsed) }.onFailure { latestFailure() }
        }
    }
}

/** 一時停止中の時間を除き、Lazy レイアウトによる破棄時は経過時間だけを保存する。 */
private class GifPosition(private var offset: Duration) {
    private var started: TimeMark? = null
    val elapsed: Duration get() = offset + (started?.elapsedNow() ?: Duration.ZERO)

    fun start() {
        started = TimeSource.Monotonic.markNow()
    }

    fun pause() {
        offset = elapsed
        started = null
    }

    /** 再生を再開するために経過ミリ秒だけを永続化する。 */
    companion object {
        val saver = Saver<GifPosition, Long>(
            save = { position -> position.elapsed.inWholeMilliseconds },
            restore = { millis -> GifPosition(millis.milliseconds) },
        )
    }
}
