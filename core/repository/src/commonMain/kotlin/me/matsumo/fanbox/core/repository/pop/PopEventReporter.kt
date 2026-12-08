package me.matsumo.fanbox.core.repository.pop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.matsumo.fanbox.core.common.util.recordException
import me.matsumo.fanbox.core.common.util.setCrashReportKey
import me.matsumo.fanbox.core.logs.category.PopLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopFallbackResult
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult
import kotlin.concurrent.Volatile

/**
 * fankt が行った PoP の手続きの結果を Firebase へ送る。
 *
 * 直った割合を数えるため、手続きごとに Analytics の `pop_attempted` を送る。直らなかったときに次の一手を決めるため、
 * 結果の要約を Crashlytics の custom key `fanbox_pop_last` に設定し、要約ごとにプロセスの中で 1 回だけ non-fatal を記録する。
 * 要約は既知の列挙・HTTP status・拒否の応答の `error` の値だけで組み立て、challenge・署名・鍵・Cookie は含まない。
 * Analytics の `steps` と `fb_steps` は 100 文字の上限に収めるため、拒否の応答の `error` の値を含めず、既知の列挙だけで表す。
 *
 * fankt はこの処理を背景の thread から呼び、ここで投げた例外は記録して捨てる。
 */
internal class PopEventReporter(private val scope: CoroutineScope) {

    private val reportedSummaries = mutableSetOf<String>()
    private val reportedSummariesMutex = Mutex()

    @Volatile
    private var pendingFallbackReport: PopFallbackReport? = null

    /** 直前に実行した WebView 予備手続きの観測結果を保持し、直後の [report] に合流させる。 */
    fun recordFallbackReport(report: PopFallbackReport) {
        pendingFallbackReport = report
    }

    fun report(attempt: FanboxPopAttempt) {
        val fallbackReport = if (attempt.fallback != null) {
            pendingFallbackReport.also { pendingFallbackReport = null }
        } else {
            null
        }
        val summary = attempt.summary(fallbackReport)

        setCrashReportKey("fanbox_pop_last", summary)

        scope.launch {
            recordOnce(summary)
            sendLog(attempt, fallbackReport)
        }
    }

    private suspend fun recordOnce(summary: String) {
        val isFirst = reportedSummariesMutex.withLock { reportedSummaries.add(summary) }

        if (isFirst) recordException(PopAttemptException("FANBOX PoP. $summary"))
    }

    // ログの送信先の設定より先に手続きが終わりうる。設定前に送ると失敗するため、設定を待ってから送る。
    private suspend fun sendLog(attempt: FanboxPopAttempt, fallbackReport: PopFallbackReport?) {
        LogConfigurator.isConfigured.first { it }
        attempt.toLog(fallbackReport).send()
    }
}

/** PoP の手続きの結果を、Crashlytics で同じ結果をまとめられるように記録する例外。 */
internal class PopAttemptException(message: String) : IllegalStateException(message)

/** 予備手続きが成功したのに元のリクエストの再送が 2xx でなかったかを判定する。 */
internal fun shouldSuppressPopFallback(attempt: FanboxPopAttempt): Boolean = attempt.fallback == FanboxPopFallbackResult.SUCCEEDED && attempt.retryStatusCode !in 200..299

/**
 * 手続きの結果の要約。
 *
 * `endpoint=post.info, required=verify, key=loaded, steps=challenge:200,verify:200, csrf_refreshed=false, failure=none, set_cookie=false, retry=200, fallback=none` の形にする。
 * 予備手続きを実行した場合は `fb_*` 項目（経過秒数を除く）も末尾へ続ける。
 */
internal fun FanboxPopAttempt.summary(fallbackReport: PopFallbackReport? = null): String = buildList {
    add("endpoint=$endpoint")
    add("required=${requiredError.label()}")
    add("key=${keyState.name.lowercase()}")
    add("steps=${stepsLabel(isErrorCodeIncluded = true)}")
    add("csrf_refreshed=$isCsrfTokenRefreshed")
    add("failure=${failure?.name?.lowercase() ?: "none"}")
    add("set_cookie=$hasSetCookie")
    add("retry=${retryStatusCode ?: "none"}")
    add("fallback=${fallback?.name?.lowercase() ?: "none"}")

    if (fallbackReport != null) {
        add("fb_outcome=${fallbackReport.outcome.label}")
        add("fb_pop_db=${fallbackReport.popDb.label}")
        add("fb_steps=${fallbackReport.stepsLabel(isErrorCodeIncluded = true)}")
        add("fb_last_path=${fallbackReport.lastPath}")
        add("fb_cookie_changed=${fallbackReport.isCookieChanged}")
    }
}.joinToString(", ")

private fun FanboxPopAttempt.toLog(fallbackReport: PopFallbackReport?): PopLog.Attempted = PopLog.attempted(
    endpoint = endpoint,
    required = requiredError.label(),
    keyState = keyState.name.lowercase(),
    steps = stepsLabel(isErrorCodeIncluded = false).take(100),
    isCsrfRefreshed = isCsrfTokenRefreshed,
    failure = failure?.name?.lowercase() ?: "none",
    retryStatus = retryStatusCode ?: 0,
    fallback = fallback?.name?.lowercase() ?: "none",
    fbOutcome = fallbackReport?.outcome?.label ?: "none",
    fbPopDb = fallbackReport?.popDb?.label ?: "none",
    fbSteps = fallbackReport?.stepsLabel(isErrorCodeIncluded = false)?.take(100) ?: "none",
    fbLastPath = fallbackReport?.lastPath ?: "none",
    fbCookieChanged = fallbackReport?.isCookieChanged ?: false,
    fbElapsedS = fallbackReport?.elapsedSeconds ?: 0,
)

private fun PopFallbackReport.stepsLabel(isErrorCodeIncluded: Boolean): String {
    if (steps.isEmpty()) return "none"

    return steps.joinToString(",") { step -> step.label(isErrorCodeIncluded) }
}

private fun FanboxPopAttempt.stepsLabel(isErrorCodeIncluded: Boolean): String = steps.joinToString(",") { step -> step.label(isErrorCodeIncluded) }

private fun FanboxPopStepResult.label(isErrorCodeIncluded: Boolean): String {
    val name = when (step) {
        FanboxPopStep.CREATE_CHALLENGE -> "challenge"
        FanboxPopStep.REGISTER_KEY -> "register"
        FanboxPopStep.VERIFY_SIGNATURE -> "verify"
    }
    // 拒否の応答が求めた PoP の種類は、次に送るべき手順を決める手掛かりになるため、status に添える。
    // PoP の種類でない拒否は、理由を区別できるよう、fankt が読めた `error` の値を添える。PoP の種類の表記と混ざらないよう `code=` を付ける。
    val errorCodeLabel = errorCode?.takeIf { isErrorCodeIncluded }?.let { code -> "code=$code" }
    val errorLabel = error?.let { "/${errorCodeLabel ?: it.label()}" }.orEmpty()

    return "$name:${statusCode ?: "none"}$errorLabel"
}

private fun FanboxPopError.label(): String = when (this) {
    FanboxPopError.KEY_REGISTRATION_REQUIRED -> "register"
    FanboxPopError.SIGNATURE_REQUIRED -> "verify"
    FanboxPopError.OTHER -> "other"
}
