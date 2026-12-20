package me.matsumo.fanbox.feature.post.gif

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds

/** GIF の遅延補正とフレーム境界、繰り返し終了を検証する。 */
class GifTimelineTest {
    private val frames = GifTimeline(
        durations = intArrayOf(40, 60, 60),
        repetitions = -1,
    )

    @Test
    fun shortDelaysUseOneHundredMilliseconds() {
        val cases = mapOf(0 to 100, 10 to 100, 19 to 100, 20 to 20, 21 to 21)

        for ((delay, expected) in cases) {
            val timeline = GifTimeline(
                durations = intArrayOf(delay, 40),
                repetitions = 0,
            )

            assertEquals(
                expected = expected.milliseconds,
                actual = timeline.frameAt(0.milliseconds).remaining,
            )
        }
    }

    @Test
    fun exactBoundariesSelectNextFrame() {
        val timeline = timeline(-1)

        assertEquals(
            expected = listOf(0, 1, 1, 1, 0, 0),
            actual = listOf(39, 40, 41, 99, 100, 101).map { millis -> timeline.frameAt(millis.milliseconds).index },
        )
    }

    @Test
    fun oneRepeatEndsAfterTwoPlays() {
        val timeline = timeline(1)

        assertEquals(
            expected = 1.milliseconds,
            actual = timeline.frameAt(199.milliseconds).remaining,
        )
        assertEquals(
            expected = GifFrame(
                index = 1,
                iteration = 1L,
                remaining = null,
            ),
            actual = timeline.frameAt(201.milliseconds),
        )
    }

    @Test
    fun zeroRepeatsAndSingleFrameStop() {
        val single = GifTimeline(
            durations = intArrayOf(50),
            repetitions = -1,
        )

        assertNull(
            actual = single.frameAt(0.milliseconds).remaining,
        )
        assertNull(
            actual = timeline(0).frameAt(101.milliseconds).remaining,
        )
    }

    @Test
    fun usesConsecutiveDependentFrame() {
        val previous = frames.frameAt(0.milliseconds)
        val next = frames.frameAt(40.milliseconds)

        assertEquals(
            expected = 0,
            actual = next.priorFrame(
                previous = previous,
                requiredFrame = 0,
                isRestorePrevious = false,
            ),
        )
        assertEquals(
            expected = -1,
            actual = next.priorFrame(
                previous = previous,
                requiredFrame = -1,
                isRestorePrevious = false,
            ),
        )
        assertEquals(
            expected = -1,
            actual = next.priorFrame(
                previous = previous,
                requiredFrame = 1,
                isRestorePrevious = false,
            ),
        )
        assertEquals(
            expected = -1,
            actual = next.priorFrame(
                previous = previous,
                requiredFrame = 0,
                isRestorePrevious = true,
            ),
        )
    }

    @Test
    fun discardsPriorFrameAfterRestartSkipOrLoop() {
        val previous = frames.frameAt(0.milliseconds)
        val next = frames.frameAt(40.milliseconds)

        assertEquals(
            expected = -1,
            actual = next.priorFrame(
                previous = null,
                requiredFrame = 0,
                isRestorePrevious = false,
            ),
        )
        assertEquals(
            expected = -1,
            actual = frames.frameAt(100.milliseconds).priorFrame(
                previous = previous,
                requiredFrame = 0,
                isRestorePrevious = false,
            ),
        )
        assertEquals(
            expected = -1,
            actual = frames.frameAt(200.milliseconds).priorFrame(
                previous = previous,
                requiredFrame = 0,
                isRestorePrevious = false,
            ),
        )
    }

    private fun timeline(repetitions: Int) = GifTimeline(
        durations = intArrayOf(40, 60),
        repetitions = repetitions,
    )
}
