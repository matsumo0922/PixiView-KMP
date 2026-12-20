package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

/** 取得直前の実行可否を判定し、前面に戻るまで開始できないときは null を返す。 */
internal interface DownloadExecution {
    suspend fun begin(run: DownloadRun, onExpired: () -> Unit): DownloadLease?
    suspend fun awaitForeground() = Unit
    fun notifyInterrupted() = Unit
    fun notifyPartial() = Unit
}

/** 一つのリクエストに対応するバックグラウンド実行の終了処理。 */
internal fun interface DownloadLease {
    suspend fun end(isSuccessful: Boolean)
}

/** Android のバックグラウンド実行は既存のサービスが管理する。 */
internal object ServiceExecution : DownloadExecution {
    override suspend fun begin(run: DownloadRun, onExpired: () -> Unit) = DownloadLease { }
}

/** 実行権の取得に失敗した場合も、バックグラウンドへの遷移で処理を中断する。 */
internal class BackgroundGrant<Id : Any>(
    private val onExpired: () -> Unit,
    private val release: (Id) -> Unit,
) {
    private var isEnded = false
    private var identifier: Id? = null

    fun acquired(id: Id?) {
        if (isEnded) {
            id?.let(release)
        } else {
            identifier = id
        }
    }

    fun backgrounded() {
        if (identifier == null) expire()
    }

    fun expire() {
        if (isEnded) return

        try {
            onExpired()
        } finally {
            end()
        }
    }

    fun end() {
        if (isEnded) return

        isEnded = true
        identifier?.let(release)
        identifier = null
    }
}

/** 保存開始と期限切れの順序を確定し、保存済みの可能性がある処理の再投入を防ぐ。 */
private enum class Phase {
    Receiving,
    Saving,
    Retry,
    Interrupted,
    Partial,
    Finished,
}

/** 待機列に戻すか、利用者に中断を通知するかを決める処理結果。 */
internal enum class RunResult {
    Completed,
    Stopped,
    Retry,
    Interrupted,
    Partial,
}

/** 実行ごとに子 Job を分離し、古い期限切れ通知の影響をこの実行内に限定する。 */
internal class DownloadRun(val key: String) {
    private val waiting = MutableStateFlow<Job?>(null)
    private var lease: DownloadLease? = null
    private lateinit var child: Job
    private lateinit var execution: DownloadExecution
    private val phase = MutableStateFlow(Phase.Receiving)
    private val cancelled = MutableStateFlow(false)

    val progress = DownloadProgress()
    val isCancelled: Boolean get() = cancelled.value

    fun cancelRetry() {
        cancelled.value = true
        waiting.value?.cancel()
    }

    fun startSaving(): Boolean {
        phase.compareAndSet(Phase.Receiving, Phase.Saving)

        return phase.value == Phase.Saving
    }

    suspend fun resumeInForeground(onWaiting: (Boolean) -> Unit) {
        val job = currentCoroutineContext()[Job] ?: error("Missing download job")

        waiting.value = job

        try {
            if (isCancelled) job.cancel()

            release()
            onWaiting(true)

            do {
                execution.awaitForeground()
                acquire()
            } while (lease == null)
        } finally {
            waiting.value = null
        }

        currentCoroutineContext().ensureActive()
        onWaiting(false)
    }

    suspend fun execute(execution: DownloadExecution, process: suspend () -> Unit): RunResult = supervisorScope {
        this@DownloadRun.execution = execution
        child = launch(start = CoroutineStart.LAZY) {
            try {
                process()
            } finally {
                finish()
            }
        }

        try {
            acquire()

            if (lease == null) child.cancel()

            child.join()

            result()
        } finally {
            // 子が前面復帰後の実行権を取得中でも、取得が終わってから最後の実行権を返す。
            withContext(NonCancellable) {
                child.cancelAndJoin()
                release()
            }
        }
    }

    private suspend fun acquire() {
        currentCoroutineContext().ensureActive()

        withContext(NonCancellable) {
            lease = execution.begin(this@DownloadRun) {
                interrupt(Phase.Retry)
            }
        }

        currentCoroutineContext().ensureActive()
    }

    private suspend fun release() {
        val current = lease ?: return

        val isSuccessful = progress.isSuccessful && !child.isCancelled

        lease = null

        withContext(NonCancellable) { current.end(isSuccessful) }
    }

    private fun result(): RunResult = when {
        phase.value == Phase.Interrupted -> RunResult.Interrupted
        phase.value == Phase.Partial -> RunResult.Partial
        phase.value == Phase.Retry && !isCancelled -> RunResult.Retry
        lease == null || child.isCancelled -> RunResult.Stopped
        else -> RunResult.Completed
    }

    // システム UI の取消と OS の期限切れを識別できないため、自動再投入を避ける。
    fun stopContinued() = interrupt(Phase.Interrupted)

    private fun interrupt(beforeSaving: Phase) {
        val shouldStop = phase.compareAndSet(Phase.Receiving, beforeSaving) ||
            phase.compareAndSet(Phase.Saving, Phase.Partial)

        if (shouldStop) child.cancel()
    }

    private fun finish() {
        phase.compareAndSet(Phase.Receiving, Phase.Finished)
        phase.compareAndSet(Phase.Saving, Phase.Finished)
    }
}
