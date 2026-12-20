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

    // 表示中のスナップショットとデコード用 Bitmap を 4 バイトずつ見積もる。
    override val size = bytes.size + 8L * width * height
    private var displayed by mutableStateOf<SkiaImage?>(null)

    override fun draw(canvas: Canvas) {
        displayed?.let { frame -> canvas.drawImage(frame, 0f, 0f) }
    }

    override suspend fun play(elapsed: Duration) = withContext(Dispatchers.Default) {
        Data.makeFromBytes(bytes).use { data ->
            Codec.makeFromData(data).use { codec -> decode(codec, elapsed) }
        }
    }

    private suspend fun decode(codec: Codec, elapsed: Duration) {
        require(codec.width == width && codec.height == height) { "Inconsistent GIF dimensions" }

        val timeline = codec.timeline()

        Bitmap().use { bitmap ->
            check(bitmap.allocPixels(codec.imageInfo)) { "Cannot allocate GIF pixels" }

            render(
                codec = codec,
                bitmap = bitmap,
                timeline = timeline,
                elapsed = elapsed,
            )
        }
    }

    private suspend fun render(
        codec: Codec,
        bitmap: Bitmap,
        timeline: GifTimeline,
        elapsed: Duration,
    ) {
        val start = TimeSource.Monotonic.markNow()
        var previous = -1

        while (true) {
            currentCoroutineContext().ensureActive()

            val now = start.elapsedNow()
            val frame = timeline.frameAt(elapsed + now)

            if (previous != frame.index) {
                // priorFrame を指定せず、部分更新や背景消去の復元を Skia に任せる。
                codec.readPixels(bitmap, frame.index)
                publish(bitmap)
                previous = frame.index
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

private fun Codec.timeline(): GifTimeline {
    val count = frameCount

    // 異常に長いデータでフレーム情報を大量に確保しないよう、最短 20ms で 200 秒分までに制限する。
    require(count in 1..10000) { "Unsupported GIF frame count" }

    return GifTimeline(
        durations = IntArray(count) { index -> if (count == 1) 0 else getFrameInfo(index).duration },
        repetitions = repetitionCount,
    )
}
