package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 実行権の有効性、期限切れと保存開始の競合、親からの取消を検証する。 */
class DownloadExecutionTest {
    @Test
    fun invalidGrantInterruptsOnlyOnBackgroundEntry() {
        val events = mutableListOf<String>()
        val grant = grant(events)

        grant.acquired(null)
        assertTrue(events.isEmpty())

        grant.backgrounded()
        grant.end()

        assertEquals(
            expected = listOf("expired"),
            actual = events,
        )
    }

    @Test
    fun completionAndExpiryReleaseValidIdentifierOnce() {
        val events = mutableListOf<String>()
        val first = grant(events)
        val second = grant(events)

        first.acquired("first")
        first.end()
        second.acquired("second")
        first.expire()
        second.backgrounded()
        second.expire()
        second.end()

        assertEquals(
            expected = listOf("first", "expired", "second"),
            actual = events,
        )
    }

    @Test
    fun expiryBeforeStartDoesNotLaunchChild() = runTest {
        val execution = FakeExecution(shouldExpireImmediately = true)
        val run = DownloadRun("first")

        verifyEarlyExpiry(run, execution)
    }

    private suspend fun verifyEarlyExpiry(run: DownloadRun, execution: FakeExecution) {
        val result = run.execute(execution) { error("unexpected start") }

        assertEquals(RunResult.Retry, result)
        assertEquals(1, execution.ends)
    }

    @Test
    fun expiryDuringSaveDoesNotRetry() = runTest {
        val execution = FakeExecution()
        val run = DownloadRun("first")

        verifySaveExpiry(run, execution)
    }

    private suspend fun verifySaveExpiry(run: DownloadRun, execution: FakeExecution) {
        val result = run.execute(execution) {
            assertTrue(
                actual = run.startSaving(),
            )
            execution.expire()
        }

        assertEquals(RunResult.Partial, result)
        assertEquals(1, execution.ends)
    }

    @Test
    fun parentCancellationEndsLeaseWithoutRequeue() = runTest {
        val execution = FakeExecution()
        val run = DownloadRun("first")

        launch {
            run.execute(execution) { awaitCancellation() }
        }.also { job ->
            execution.started.await()
            job.cancelAndJoin()
            verifyCancelled(run, execution)
        }
    }

    private fun verifyCancelled(run: DownloadRun, execution: FakeExecution) {
        assertFalse(run.isCancelled)
        assertEquals(1, execution.ends)
        assertEquals(0, execution.partial)
    }

    private fun grant(events: MutableList<String>) = BackgroundGrant<String>(
        onExpired = { events.add("expired") },
        release = { events.add(it) },
    )
}

/** OS からの期限切れを任意の時点で発生させる。 */
internal class FakeExecution(
    private val shouldExpireImmediately: Boolean = false,
) : DownloadExecution {
    val started = CompletableDeferred<Unit>()
    val resumed = CompletableDeferred<Unit>()
    var ends = 0
    var partial = 0
    var interruptions = 0
    var isContinued = false
    var isForeground = true
    private lateinit var handler: () -> Unit

    override suspend fun begin(run: DownloadRun, onExpired: () -> Unit): DownloadLease? {
        if (!isForeground) return null

        handler = if (isContinued) run::stopContinued else onExpired
        started.complete(Unit)

        if (shouldExpireImmediately) expire()

        return DownloadLease { ends++ }
    }

    override suspend fun awaitForeground() {
        resumed.await()
        isForeground = true
    }

    fun expire() {
        isForeground = false
        handler()
    }

    override fun notifyInterrupted() {
        interruptions++
    }

    override fun notifyPartial() {
        partial++
    }
}
