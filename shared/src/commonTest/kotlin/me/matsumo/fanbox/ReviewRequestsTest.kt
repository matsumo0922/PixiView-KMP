package me.matsumo.fanbox

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals

/** 予約の変化に対する判定とレビュー依頼の配信を検証する。 */
class ReviewRequestsTest {
    @Test
    fun initiallyReserved() = runTest {
        assertEquals(
            expected = listOf(true),
            actual = decisions(
                count = 3,
                sizes = listOf(1),
            ),
        )
    }

    @Test
    fun onlyStartsOfQueues() = runTest {
        assertEquals(
            expected = listOf(true, true),
            actual = decisions(
                count = 4,
                sizes = listOf(0, 1, 2, 0, 1),
            ),
        )
    }

    @Test
    fun beforeThirdLaunch() = runTest {
        assertEquals(
            expected = listOf(false),
            actual = decisions(
                count = 2,
                sizes = listOf(1),
            ),
        )
    }

    @Test
    fun conflatesWhileStoppedAndDoesNotReplayOnReattachment() = runTest {
        checkReattachment()
    }

    private suspend fun decisions(count: Int, sizes: List<Int>): List<Boolean> {
        val results = mutableListOf<Boolean>()

        ReviewRequests().observe(
            reservations = sizes.asFlow().map { size -> List(size) { Unit } },
            launchCount = { count },
            report = results::add,
        )

        return results
    }

    private suspend fun TestScope.checkReattachment() {
        val reviews = ReviewRequests()
        val reserved = listOf(Unit)
        reviews.observe(
            reservations = flowOf(reserved, emptyList(), reserved),
            launchCount = { 3 },
            report = {},
        )

        assertEquals(
            expected = 1,
            actual = collectPending(reviews),
        )
        assertEquals(
            expected = 0,
            actual = collectPending(reviews),
        )
    }

    private suspend fun TestScope.collectPending(reviews: ReviewRequests): Int {
        var received = 0
        val collector = launch { reviews.requests.collect { received++ } }
        yield()
        collector.cancel()

        return received
    }
}
