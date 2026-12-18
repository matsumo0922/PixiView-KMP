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
    var openedAt: TimeMark? = null
    val pendingOpen = launch(start = CoroutineStart.UNDISPATCHED) {
        isConfigured.first { it }
        sendLog(
            ApplicationLog.open(),
        )
        openedAt = timeSource.markNow()
    }

    return {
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
