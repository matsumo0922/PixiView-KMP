package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.model.FanboxDownloadItems

/** 停止時点で復帰の購読を開始し、後処理中の前面復帰も検知する。メインスレッドで使用する。 */
internal class DownloadActivation(private val observe: () -> CompletableDeferred<Unit>) {
    private var next: CompletableDeferred<Unit>? = null
    val isWaiting: Boolean get() = next?.isActive == true

    fun stop(window: DownloadWindow, isContinued: Boolean): Boolean {
        if (!window.expire(isContinued)) return false

        // UIKit の期限切れでは、後から処理中の要求が先頭に戻ることがある。
        if (window.progress.hasPending || !isContinued) next = observe()

        return true
    }

    suspend fun awaitForeground(isForeground: () -> Boolean) {
        if (!isWaiting && isForeground()) return

        val ready = next ?: observe()

        try {
            ready.await()
        } finally {
            ready.cancel()

            if (next === ready) next = null
        }
    }
}

/** 実行権を所有する間だけ、次のリクエストを登録できる。 */
internal sealed interface WindowSlot

/** 子を登録できる状態。null は実行権の終了を表す。 */
private object Available : WindowSlot

/** 取得ごとに停止先を分離し、期限切れと次の処理の開始を直列化する。 */
internal class DownloadWindow(val progress: QueueProgress) {
    private val slot = MutableStateFlow<WindowSlot?>(Available)
    val isOpen: Boolean get() = slot.value != null

    fun attach(run: DownloadRun): Boolean = slot.compareAndSet(Available, run)

    fun detach(run: DownloadRun) {
        slot.compareAndSet(run, Available)
    }

    fun close(): Boolean = slot.compareAndSet(Available, null)

    fun expire(isContinued: Boolean): Boolean {
        val previous = slot.getAndUpdate { null } ?: return false

        (previous as? DownloadRun)?.interrupt(isContinued)

        return true
    }
}

/** 実行中の 1 件を含む件数と、受信・保存を合わせた処理量。 */
internal data class QueueSnapshot(
    val processed: Int,
    val total: Int,
    val units: Long,
)

/** キューへの追加・取消と進行中の処理を同じ単位で公開する。 */
internal class QueueProgress(private val pending: StateFlow<List<FanboxDownloadItems>>) {
    /** 処理済み件数と現在の 1 件の進捗。 */
    private data class Position(
        val processed: Int = 0,
        val key: String? = null,
        val units: Int = 0,
    )

    private val position = MutableStateFlow(Position())

    // combine に届いた片方の古い値と組み合わせず、現在の両方の値を参照する。
    val updates = combine(position, pending) { _, _ -> current }.distinctUntilChanged()
    val hasPending: Boolean get() = pending.value.isNotEmpty()
    val current get() = snapshot(position.value, pending.value)

    fun start(key: String?) {
        position.update { it.copy(key = key) }
    }

    fun advance(units: Int) {
        // 次の要求がないことを確定するまで最後の 1 単位を残す。
        val next = units.coerceAtMost(999)

        position.update { previous ->
            val advanced = maxOf(previous.units, next)

            previous.copy(units = advanced)
        }
    }

    fun finish() {
        position.update { Position(processed = it.processed + 1) }
    }

    private fun snapshot(value: Position, queue: List<FanboxDownloadItems>): QueueSnapshot {
        val isClaimed = value.key != null && value.key != queue.firstOrNull()?.key
        val total = value.processed + queue.size + if (isClaimed) 1 else 0

        return QueueSnapshot(
            processed = value.processed,
            total = total,
            units = value.processed * 1000L + value.units,
        )
    }
}

/** キューを処理する単一の親が、写真の許可待ちを除いて実行権を保持する。 */
internal class DownloadSession(private val execution: DownloadExecution, val progress: QueueProgress) {
    private var window = DownloadWindow(progress)
    private var lease: DownloadLease? = null
    private var hasFailed = false

    val isOpen: Boolean get() = lease != null && window.isOpen

    suspend fun execute(process: suspend () -> Unit) {
        var finished = false

        try {
            acquire()

            if (!isOpen) return

            process()
            finished = true
        } finally {
            val completed = finished && !hasFailed && progress.current.processed > 0

            release(completed)
        }
    }

    fun attach(run: DownloadRun): Boolean = window.attach(run)

    fun detach(run: DownloadRun) = window.detach(run)

    fun record(isSuccessful: Boolean) {
        if (!isSuccessful) hasFailed = true

        progress.finish()
    }

    suspend fun pause(run: DownloadRun) {
        detach(run)
        release(false)
        currentCoroutineContext().ensureActive()
    }

    suspend fun resume(run: DownloadRun) {
        do {
            execution.awaitForeground()
            acquire(run)
        } while (lease == null)
    }

    private suspend fun acquire(
        run: DownloadRun? = null,
    ) {
        currentCoroutineContext().ensureActive()

        window = DownloadWindow(progress)

        if (run != null) window.attach(run)

        withContext(NonCancellable) {
            lease = execution.begin(window)
        }

        currentCoroutineContext().ensureActive()
    }

    private suspend fun release(isSuccessful: Boolean) {
        val current = lease ?: return
        val closed = window.close()

        lease = null

        withContext(NonCancellable) {
            current.end(
                isSuccessful = closed && isSuccessful,
            )
        }
    }
}
