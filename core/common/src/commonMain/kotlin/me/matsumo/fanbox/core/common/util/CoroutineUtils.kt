package me.matsumo.fanbox.core.common.util

import io.github.aakira.napier.Napier
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration.Companion.milliseconds

suspend fun <T> suspendRunCatching(block: suspend () -> T): Result<T> = suspendRunCatching(::recordException, block)

/** 取消を呼び出し側へ伝え、それ以外の失敗を指定の送信先へ報告する。 */
suspend fun <T> suspendRunCatching(reportFailure: (Throwable) -> Unit, block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancellationException: CancellationException) {
    throw cancellationException
} catch (exception: Throwable) {
    reportFailure(exception)
    Napier.i {
        "Failed to evaluate a suspendRunCatchingBlock. Returning failure Result.\n${exception.stackTraceToString().take(1000)}"
    }
    Result.failure(exception)
}

suspend fun waitFor(flagChecker: () -> Boolean) {
    while (!flagChecker()) {
        coroutineContext.ensureActive()
        delay(100.milliseconds)
    }
}
