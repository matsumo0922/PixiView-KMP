package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import me.matsumo.fanbox.core.logs.category.PostsLog
import me.matsumo.fanbox.core.logs.logger.send
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

/** 再投入をまたいで操作と未完了の request を対応付ける。 */
internal class DownloadOperations(
    private val emit: (PostsLog) -> Unit = { it.send() },
) {
    private val pending = MutableStateFlow(emptyMap<String, DownloadOperation>())

    fun accept(
        keys: List<String>,
        source: String,
        type: String,
    ) {
        if (keys.isEmpty()) return

        val operation = DownloadOperation(
            count = keys.size,
            source = source,
            emit = emit,
        )
        val entries = keys.associateWith { operation }

        pending.update { it + entries }
        operation.request(type)
    }

    fun finish(key: String, outcome: DownloadOutcome) {
        val operation = pending.getAndUpdate { it - key }[key] ?: return

        operation.finish(outcome)
    }
}

/** 最終試行の item 数。投稿自体の解決失敗は item 数に加えない。 */
internal data class DownloadOutcome(
    val saved: Int = 0,
    val failed: Int = 0,
    val unresolved: Boolean = false,
    val interrupted: Boolean = false,
    val cancelled: Boolean = false,
) {
    operator fun plus(other: DownloadOutcome) = DownloadOutcome(
        saved = saved + other.saved,
        failed = failed + other.failed,
        unresolved = unresolved || other.unresolved,
        interrupted = interrupted || other.interrupted,
        cancelled = cancelled || other.cancelled,
    )

    fun result(): String {
        val failure = failed > 0 || unresolved
        val incomplete = failure || interrupted || cancelled

        return when {
            saved > 0 && incomplete -> "partial"
            saved > 0 -> "success"
            failure -> "failed"
            interrupted -> "interrupted"
            cancelled -> "cancelled"
            else -> "empty"
        }
    }
}

/** 操作ごとに一度だけ受付を通知し、最後の request が確定するまで結果を保持する。 */
internal class DownloadOperation(
    private val count: Int,
    private val source: String,
    private val emit: (PostsLog) -> Unit = { it.send() },
) {
    private val id = Uuid.random().toHexString()
    private val start = TimeSource.Monotonic.markNow()
    private val totals = MutableStateFlow(count to DownloadOutcome())

    fun request(type: String) {
        emit(
            PostsLog.downloadRequested(
                source = source,
                type = type,
                requestCount = count,
                operationId = id,
            ),
        )
    }

    fun finish(outcome: DownloadOutcome) {
        val (remaining, total) = totals.getAndUpdate { (left, sum) -> left - 1 to (sum + outcome) }

        if (remaining != 1) return

        val final = total + outcome

        emit(
            PostsLog.downloadFinished(
                source = source,
                result = final.result(),
                successCount = final.saved,
                failureCount = final.failed,
                elapsedS = start.elapsedNow().inWholeSeconds.toInt(),
                operationId = id,
            ),
        )
    }
}
