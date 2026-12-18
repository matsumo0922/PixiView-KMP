package me.matsumo.fanbox.core.common.util

import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.getStackTraceAddresses

/** iOS のクラッシュレポートに Kotlin の例外と診断情報を記録する。 */
interface CrashReporter {
    fun record(
        name: String,
        message: String,
        addresses: List<Long>,
    )

    fun setKey(key: String, value: String)
}

@Volatile
private var crashReporter: CrashReporter? = null

/** Swift の実装を登録する。登録前と null による解除後は記録を破棄し、後から再送しない。 */
fun registerCrashReporter(reporter: CrashReporter?) {
    crashReporter = reporter
}

actual fun recordException(exception: Throwable) {
    report(exception, false)
}

actual fun recordDiagnostic(exception: Throwable) {
    report(exception, true)
}

/** 原因例外の本文やスタックを混在させず、渡された例外だけを 1 件として記録する。 */
@OptIn(ExperimentalNativeApi::class)
private fun report(exception: Throwable, isDiagnostic: Boolean) {
    crashReporter?.record(
        name = exception::class.simpleName ?: "Throwable",
        message = crashReportMessage(
            exception = exception,
            isDiagnostic = isDiagnostic,
        ),
        addresses = exception.getStackTraceAddresses(),
    )
}

actual fun setCrashReportKey(key: String, value: String) {
    crashReporter?.setKey(
        key = key,
        value = value,
    )
}
