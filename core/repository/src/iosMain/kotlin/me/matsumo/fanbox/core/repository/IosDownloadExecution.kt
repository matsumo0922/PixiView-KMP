package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIBackgroundTaskInvalid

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

/** UIKit の識別子と通知の購読をリクエストごとにメインスレッドで管理する。 */
internal class IosDownloadExecution(private val notices: InterruptedDownloads) : DownloadExecution {
    override fun notifyInterrupted() = notices.notifyInterrupted()
    override fun notifyPartial() = notices.notifyPartial()

    override suspend fun begin(run: DownloadRun, onExpired: () -> Unit): DownloadLease? = withContext(Dispatchers.Main.immediate) {
        if (!isForeground()) return@withContext null

        beginTask(run, onExpired)
    }

    override suspend fun awaitForeground() = withContext(Dispatchers.Main.immediate) {
        if (isForeground()) return@withContext

        waitForActivation()
    }

    private suspend fun waitForActivation() {
        val ready = CompletableDeferred<Unit>()
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { ready.complete(Unit) }

        try {
            ready.await()
        } finally {
            center.removeObserver(observer)
        }
    }

    private fun beginTask(run: DownloadRun, onExpired: () -> Unit): DownloadLease {
        val app = UIApplication.sharedApplication
        val grant = BackgroundGrant(
            onExpired = onExpired,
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
        ) { grant.backgrounded() }

        val continuation = continueDownload(run, grant::end)

        return DownloadLease { isSuccessful ->
            withContext(Dispatchers.Main.immediate) {
                center.removeObserver(observer)
                grant.end()
                continuation?.end(isSuccessful)
            }
        }
    }
}

internal fun isForeground(): Boolean = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive

/** Swift が担当する継続処理。単一の待機列からメインスレッドで直列に呼び出す。 */
interface ContinuedDownload {
    fun submit(onStarted: () -> Unit, onStopped: () -> Unit): Boolean
    fun update(units: Int)
    fun finish(isSuccessful: Boolean)
}

private var scheduler: ContinuedDownload? = null

fun registerContinuedDownload(bridge: ContinuedDownload) {
    scheduler = bridge
}

private fun continueDownload(run: DownloadRun, onStarted: () -> Unit): DownloadLease? {
    val bridge = scheduler
    val accepted = submitContinuation(bridge != null) {
        requireNotNull(bridge).submit(
            onStarted = onStarted,
            onStopped = run::stopContinued,
        )
    }

    if (!accepted || bridge == null) return null

    val updates = CoroutineScope(Dispatchers.Main.immediate).launch {
        run.progress.units.collect(bridge::update)
    }

    return DownloadLease { isSuccessful ->
        updates.cancel()
        bridge.finish(isSuccessful)
    }
}
