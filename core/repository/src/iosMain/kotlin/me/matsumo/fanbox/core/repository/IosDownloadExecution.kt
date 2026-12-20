package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIBackgroundTaskInvalid

/** 前面復帰時に、重複の危険がある保存の中断を一度だけ知らせる。 */
class InterruptedDownloads {
    private val pending = MutableStateFlow(false)
    val partial = pending.asStateFlow()

    internal fun notifyPartial() {
        pending.value = true
    }

    fun acknowledge() {
        pending.value = false
    }
}

/** UIKit の識別子と通知の購読をリクエストごとにメインスレッドで管理する。 */
internal class IosDownloadExecution(private val notices: InterruptedDownloads) : DownloadExecution {
    override fun notifyPartial() = notices.notifyPartial()

    override suspend fun begin(onExpired: () -> Unit): DownloadLease? = withContext(Dispatchers.Main.immediate) {
        if (!isForeground()) return@withContext null

        beginTask(onExpired)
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

    private fun beginTask(onExpired: () -> Unit): DownloadLease {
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

        return DownloadLease {
            withContext(Dispatchers.Main.immediate) {
                center.removeObserver(observer)
                grant.end()
            }
        }
    }
}

internal fun isForeground(): Boolean = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
