package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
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

        execution.testSession().execute { error("unexpected start") }

        assertEquals(1, execution.ends)
    }

    @Test
    fun stoppedWindowRejectsNextChildAndLateExpiration() = runTest {
        val execution = FakeExecution()
        val session = execution.testSession()

        session.execute { verifyBetweenRequests(session, execution) }
    }

    private suspend fun verifyBetweenRequests(session: DownloadSession, execution: FakeExecution) {
        val first = DownloadRun("first", session)
        val next = DownloadRun("next", session)
        val completed = first.execute { }

        execution.expire()

        val result = next.execute { error("unexpected start") }
        val window = execution.windows.single()

        assertEquals(RunResult.Completed, completed)
        assertEquals(RunResult.Stopped, result)
        assertFalse(
            actual = window.expire(true),
        )
    }

    @Test
    fun expiryDuringSaveDoesNotRetry() = runTest {
        val execution = FakeExecution()
        val session = execution.testSession()

        session.execute {
            val run = DownloadRun("first", session)

            verifySaveExpiry(run, execution)
        }

        assertEquals(1, execution.ends)
    }

    private suspend fun verifySaveExpiry(run: DownloadRun, execution: FakeExecution) {
        val result = run.execute {
            assertTrue(
                actual = run.startSaving(),
            )
            execution.expire()
        }

        assertEquals(RunResult.Partial, result)
    }

    @Test
    fun parentCancellationEndsLeaseWithoutRequeue() = runTest {
        val execution = FakeExecution()
        val session = execution.testSession()
        val run = DownloadRun("first", session)

        launch {
            session.execute { run.execute { awaitCancellation() } }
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

internal fun DownloadExecution.testSession(): DownloadSession = DownloadSession(
    execution = this,
    progress = QueueProgress(
        pending = MutableStateFlow(emptyList()),
    ),
)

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
    val windows = mutableListOf<DownloadWindow>()
    val results = mutableListOf<Boolean>()
    private val activation = DownloadActivation { resumed }

    override suspend fun begin(window: DownloadWindow): DownloadLease? {
        if (!isForeground) return null

        windows.add(window)
        started.complete(Unit)

        if (shouldExpireImmediately) expire()

        return DownloadLease { success ->
            ends++
            results.add(success)
        }
    }

    override suspend fun awaitForeground() {
        activation.awaitForeground { isForeground }
        isForeground = true
    }

    fun expire() {
        activation.stop(
            window = windows.last(),
            isContinued = isContinued,
        )
    }

    override fun notifyInterrupted() {
        interruptions++
    }

    override fun notifyPartial() {
        partial++
    }
}
