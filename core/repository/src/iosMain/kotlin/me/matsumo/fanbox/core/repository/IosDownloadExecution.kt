package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIBackgroundTaskInvalid
import kotlin.time.Duration
import kotlin.time.TimeSource.Monotonic

/** 前面復帰時に、重複の危険がある保存の中断と保存開始前の停止を一度だけ知らせる。 */
class InterruptedDownloads {
    private val stopped = MutableStateFlow(false)
    val interrupted = stopped.asStateFlow()

    private val pending = MutableStateFlow(false)
    val partial = pending.asStateFlow()

    internal fun notifyInterrupted() {
        stopped.value = true
    }

    fun acknowledgeInterruption() {
        stopped.value = false
    }

    internal fun notifyPartial() {
        pending.value = true
    }

    fun acknowledge() {
        pending.value = false
    }
}

/** UIKit の識別子と通知の購読をキューの実行ごとにメインスレッドで管理する。 */
internal class IosDownloadExecution(private val notices: InterruptedDownloads) : DownloadExecution {
    private val activation = DownloadActivation(::observeActivation)

    override fun notifyInterrupted() = notices.notifyInterrupted()
    override fun notifyPartial() = notices.notifyPartial()

    override suspend fun begin(window: DownloadWindow): DownloadLease? = withContext(Dispatchers.Main.immediate) {
        if (!isForeground() || activation.isWaiting) return@withContext null

        beginTask(window)
    }

    override suspend fun awaitForeground() = withContext(Dispatchers.Main.immediate) {
        activation.awaitForeground(::isForeground)
    }

    private fun observeActivation(): CompletableDeferred<Unit> {
        val ready = CompletableDeferred<Unit>()
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) {
            NSLog("DownloadSession: activated")
            ready.complete(Unit)
        }

        ready.invokeOnCompletion {
            center.removeObserver(observer)
        }

        return ready
    }

    private fun stop(window: DownloadWindow, isContinued: Boolean) {
        if (!activation.stop(window, isContinued)) return

        val reason = if (isContinued) "continued stopped" else "UIKit expired"

        NSLog("DownloadSession: $reason ${window.progress.current}")
    }

    private fun beginTask(window: DownloadWindow): DownloadLease {
        val started = Monotonic.markNow()
        val app = UIApplication.sharedApplication
        val grant = BackgroundGrant(
            onExpired = { stop(window, false) },
            release = app::endBackgroundTask,
        )
        val identifier = app.beginBackgroundTaskWithName(
            taskName = "Post download",
            expirationHandler = grant::expire,
        )

        grant.acquired(
            id = identifier.takeUnless { it == UIBackgroundTaskInvalid },
        )

        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) {
            NSLog("DownloadSession: background ${window.progress.current}")
            grant.backgrounded()
        }

        NSLog("DownloadSession: begin UIKit valid=${identifier != UIBackgroundTaskInvalid} ${window.progress.current}")

        val continuation = continueDownload(
            progress = window.progress,
            onStarted = grant::end,
            onStopped = { stop(window, true) },
        )

        if (continuation == null) NSLog("DownloadSession: UIKit only")

        return DownloadLease { isSuccessful ->
            withContext(Dispatchers.Main.immediate) {
                center.removeObserver(observer)
                grant.end()
                finishSession(
                    continuation = continuation,
                    isSuccessful = isSuccessful,
                    snapshot = window.progress.current,
                    elapsed = started.elapsedNow(),
                )
            }
        }
    }
}

private suspend fun finishSession(
    continuation: DownloadLease?,
    isSuccessful: Boolean,
    snapshot: QueueSnapshot,
    elapsed: Duration,
) {
    NSLog("DownloadSession: end success=$isSuccessful active=${isForeground()} elapsed=$elapsed $snapshot")
    continuation?.end(isSuccessful)
}

internal fun isForeground(): Boolean = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive

/** Swift が担当する継続処理。単一の待機列からメインスレッドで直列に呼び出す。 */
interface ContinuedDownload {
    fun submit(onStarted: () -> Unit, onStopped: () -> Unit): Boolean
    fun update(
        units: Long,
        processed: Int,
        total: Int,
    )
    fun finish(isSuccessful: Boolean)
}

private var scheduler: ContinuedDownload? = null

fun registerContinuedDownload(bridge: ContinuedDownload) {
    scheduler = bridge
}

private fun continueDownload(
    progress: QueueProgress,
    onStarted: () -> Unit,
    onStopped: () -> Unit,
): DownloadLease? {
    val bridge = scheduler
    val accepted = submitContinuation(bridge != null) {
        requireNotNull(bridge).submit(
            onStarted = onStarted,
            onStopped = onStopped,
        )
    }

    if (!accepted || bridge == null) return null

    bridge.publish(progress.current)

    val updates = CoroutineScope(Dispatchers.Main.immediate).launch {
        progress.updates.collect { snapshot -> bridge.publish(snapshot) }
    }

    return DownloadLease { isSuccessful ->
        updates.cancel()
        bridge.publish(progress.current)
        bridge.finish(isSuccessful)
    }
}

private fun ContinuedDownload.publish(snapshot: QueueSnapshot) {
    update(
        units = snapshot.units,
        processed = snapshot.processed,
        total = snapshot.total,
    )
}
