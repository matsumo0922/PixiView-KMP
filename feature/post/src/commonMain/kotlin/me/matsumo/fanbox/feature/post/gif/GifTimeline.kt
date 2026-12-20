package me.matsumo.fanbox.feature.post.gif

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** 再生位置と、次に画像を更新するまでの時間。終了後は最終画像を保持する。 */
internal data class GifFrame(
    val index: Int,
    val iteration: Long,
    val remaining: Duration?,
) {
    /** 同じ周回で直前の画素をそのまま使えるときだけ、そのフレーム番号を返す。 */
    fun priorFrame(
        previous: GifFrame?,
        requiredFrame: Int,
        isRestorePrevious: Boolean,
    ): Int {
        if (previous == null || previous.iteration != iteration) return -1

        val isContinuous = previous.index + 1 == index && previous.index >= requiredFrame
        val shouldReuse = isContinuous && requiredFrame >= 0 && !isRestorePrevious

        return if (shouldReuse) previous.index else -1
    }
}

/** 各フレームの終了時刻を累積し、デコードに費やした時間も含めて表示位置を決める。 */
internal class GifTimeline(durations: IntArray, repetitions: Int) {
    private val ends = LongArray(durations.size)
    private val cycle: Long
    private val plays = if (repetitions < 0) null else repetitions + 1L

    init {
        require(durations.isNotEmpty()) { "GIF needs at least one frame" }

        var end = 0L
        for ((index, duration) in durations.withIndex()) {
            // Coil の Android 向け補正に合わせ、20ms 未満の過剰な更新を 100ms に置換する。
            end += if (duration < 20) 100 else duration
            ends[index] = end
        }

        cycle = end
    }

    fun frameAt(elapsed: Duration): GifFrame {
        val millis = elapsed.inWholeMilliseconds
        val iteration = millis / cycle
        val isFinished = plays != null && iteration >= plays

        if (ends.size == 1 || isFinished) {
            return GifFrame(
                index = ends.lastIndex,
                iteration = if (ends.size == 1) 0L else requireNotNull(plays) - 1,
                remaining = null,
            )
        }

        val position = millis % cycle
        val match = ends.asList().binarySearch(position)
        val index = if (match >= 0) match + 1 else match.inv()

        return GifFrame(
            index = index,
            iteration = iteration,
            remaining = (ends[index] - position).milliseconds,
        )
    }
}
