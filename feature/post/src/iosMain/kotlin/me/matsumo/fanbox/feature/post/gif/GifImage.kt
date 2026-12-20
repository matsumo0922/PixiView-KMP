package me.matsumo.fanbox.feature.post.gif

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.Canvas
import coil3.Image
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.impl.use
import kotlin.time.Duration
import kotlin.time.TimeSource
import org.jetbrains.skia.Image as SkiaImage

/** 圧縮データを保持し、描画側には更新の完了した画像だけを公開する。 */
internal class GifImage(
    override val width: Int,
    override val height: Int,
    private val bytes: ByteArray,
) : Image,
    GifPlayback {
    override val shareable = false

    // 圧縮データと Skia 側のコピーに加え、公開時の新旧画像と作業用 Bitmap を各 4 バイト/画素で見積もる。
    override val size = 2L * bytes.size + 12L * width * height

    // 再生開始前のスクロール中も表示できるように、Coil のデコード時に先頭画像だけを作る。
    private var displayed by mutableStateOf<SkiaImage?>(firstFrame())

    override fun draw(canvas: Canvas) {
        displayed?.let { frame -> canvas.drawImage(frame, 0f, 0f) }
    }

    private fun firstFrame(): SkiaImage = withBitmap { codec, bitmap ->
        codec.readPixels(bitmap, 0)

        SkiaImage.makeFromBitmap(bitmap)
    }

    override suspend fun play(elapsed: Duration) = withContext(Dispatchers.Default) {
        withBitmap { codec, bitmap ->
            render(
                codec = codec,
                bitmap = bitmap,
                timeline = codec.timeline(),
                elapsed = elapsed,
            )
        }
    }

    private inline fun <T> withBitmap(block: (Codec, Bitmap) -> T): T {
        Data.makeFromBytes(bytes).use { data ->
            Codec.makeFromData(data).use { codec ->
                require(codec.width == width && codec.height == height) { "Inconsistent GIF dimensions" }

                return codec.withPixels(block)
            }
        }
    }

    private suspend fun render(
        codec: Codec,
        bitmap: Bitmap,
        timeline: GifTimeline,
        elapsed: Duration,
    ) {
        val start = TimeSource.Monotonic.markNow()
        var previous: GifFrame? = null

        while (true) {
            currentCoroutineContext().ensureActive()

            val now = start.elapsedNow()
            val frame = timeline.frameAt(elapsed + now)

            if (previous?.index != frame.index) {
                val prior = codec.priorFrameFor(frame, previous)

                codec.readPixels(
                    bitmap = bitmap,
                    frame = frame.index,
                    priorFrame = prior,
                )
                publish(bitmap)
                previous = frame
            }

            val remaining = frame.remaining ?: return

            delay(remaining - (start.elapsedNow() - now))
        }
    }

    private suspend fun publish(bitmap: Bitmap) {
        val next = SkiaImage.makeFromBitmap(bitmap)
        var isPublished = false

        try {
            withContext(Dispatchers.Main.immediate) {
                replaceFrame(next)
                isPublished = true
            }
        } finally {
            if (!isPublished) next.close()
        }
    }

    override fun release() = replaceFrame(null)

    private fun replaceFrame(next: SkiaImage?) {
        val old = displayed

        displayed = next
        old?.close()
    }
}

private inline fun <T> Codec.withPixels(block: (Codec, Bitmap) -> T): T = Bitmap().use { bitmap ->
    check(bitmap.allocPixels(imageInfo)) { "Cannot allocate GIF pixels" }

    block(this, bitmap)
}

private fun Codec.priorFrameFor(frame: GifFrame, previous: GifFrame?): Int {
    if (previous == null || frame.index == 0) return -1

    return frame.priorFrame(
        previous = previous,
        requiredFrame = getFrameInfo(frame.index).requiredFrame,
        isRestorePrevious = getFrameInfo(previous.index).disposalMethod == AnimationDisposalMode.RESTORE_PREVIOUS,
    )
}

private fun Codec.timeline(): GifTimeline {
    val count = frameCount

    // 異常に長いデータでフレーム情報を大量に確保しないよう、最短 20ms で 200 秒分までに制限する。
    require(count in 1..10000) { "Unsupported GIF frame count" }

    return GifTimeline(
        durations = IntArray(count) { index -> if (count == 1) 0 else getFrameInfo(index).duration },
        repetitions = repetitionCount,
    )
}
