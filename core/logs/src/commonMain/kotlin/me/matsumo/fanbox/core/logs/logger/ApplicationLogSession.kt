package me.matsumo.fanbox.core.logs.logger

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.logs.category.ApplicationLog
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 画面の表示ごとに設定完了を待って open を送り、停止時に呼ぶ処理を返す。
 * 開始と停止は同じメインスレッドで行う。設定待ちのまま停止した場合はどちらも送らない。
 */
fun CoroutineScope.startApplicationLogging(
    isConfigured: StateFlow<Boolean> = LogConfigurator.isConfigured,
    timeSource: TimeSource = TimeSource.Monotonic,
    sendLog: (ApplicationLog) -> Unit = { it.send() },
): () -> Unit {
    val trigger = ApplicationVisibility.begin()
    var openedAt: TimeMark? = null
    val pendingOpen = launch(start = CoroutineStart.UNDISPATCHED) {
        isConfigured.first { it }
        sendLog(
            ApplicationLog.open(trigger),
        )
        openedAt = timeSource.markNow()
    }

    return {
        ApplicationVisibility.end()
        pendingOpen.cancel()
        openedAt?.let { start ->
            val stayTime = start.elapsedNow().inWholeSeconds

            sendLog(
                ApplicationLog.close(stayTime),
            )
        }
        openedAt = null
    }
}

/** 前面化の開始時にだけ契機を消費する。開始後に届いた通知は次回へ持ち越さない。 */
object ApplicationVisibility {
    private var pending = "normal"
    var foreground: Boolean? = null
        private set

    fun incoming(notification: Boolean) {
        if (foreground != true) pending = if (notification) "notification" else "deep_link"
    }

    internal fun begin(): String {
        val trigger = pending

        foreground = true
        pending = "normal"

        return trigger
    }

    internal fun end() {
        foreground = false
    }
}

/** Activity の構成変更を跨いで同じ ViewModel に前面期間を保持する。 */
class ForegroundSession(private val begin: () -> () -> Unit) {
    private var close: (() -> Unit)? = null

    fun start() {
        if (close == null) close = begin()
    }

    fun stop(changingConfiguration: Boolean) {
        if (changingConfiguration) return

        close?.invoke()
        close = null
    }
}
