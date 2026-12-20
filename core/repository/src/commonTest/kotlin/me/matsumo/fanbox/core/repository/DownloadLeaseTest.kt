package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** 復帰時の取得と親の取消が重なっても、取得された実行権を一度ずつ終了する。 */
class DownloadLeaseTest {
    @Test
    fun cancellationDuringReacquisitionReleasesBothLeases() = runTest {
        val execution = DelayedExecution()
        val parent = startDownload(execution)

        cancelDuringAcquisition(parent, execution)
    }

    private fun TestScope.startDownload(execution: DelayedExecution): Job = launch {
        val session = execution.testSession()
        val run = DownloadRun("test", session)

        session.execute { run.execute { run.resumeInForeground { } } }
    }

    private suspend fun cancelDuringAcquisition(parent: Job, execution: DelayedExecution) {
        execution.acquiring.await()
        parent.cancel()
        execution.allowReturn.complete(Unit)
        parent.join()

        assertEquals(
            expected = listOf(1, 2),
            actual = execution.released,
        )
    }

    /** 2 回目の取得が始まった時点で親を取り消すため、取得完了をテスト側で制御する。 */
    private class DelayedExecution : DownloadExecution {
        val acquiring = CompletableDeferred<Unit>()
        val allowReturn = CompletableDeferred<Unit>()
        val released = mutableListOf<Int>()
        private var count = 0

        override suspend fun begin(window: DownloadWindow): DownloadLease {
            val id = ++count

            if (id == 2) {
                acquiring.complete(Unit)
                allowReturn.await()
            }

            return DownloadLease { isSuccessful ->
                assertFalse(isSuccessful)
                released.add(id)
            }
        }
    }
}
