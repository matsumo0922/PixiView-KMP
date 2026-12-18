package me.matsumo.fanbox.core.repository.pop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.matsumo.fanbox.core.common.util.recordDiagnostic
import me.matsumo.fanbox.core.common.util.setCrashReportKey
import me.matsumo.fanbox.core.logs.category.PopLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult

/**
 * fankt が行った PoP の手続きの結果を Firebase へ送る。
 *
 * 結果の要約を Crashlytics の custom key に設定し、要約ごとにプロセスの中で 1 回だけ non-fatal を記録する。
 * 要約は既知の列挙・HTTP status・拒否の応答の `error` の値だけで組み立て、challenge・署名・鍵・Cookie は含まない。
 * Analytics の `steps` は既知の列挙だけで 100 文字以内に収め、最後の応答の拒否理由は `error_code` で送る。
 */
internal class PopEventReporter(private val scope: CoroutineScope) {

    private val reportedSummaries = mutableSetOf<String>()
    private val reportedSummariesMutex = Mutex()

    fun report(
        attempt: FanboxPopAttempt,
        minutesSinceLastPopSuccess: Int = -1,
        elapsedType: String = "never",
        isForced: Boolean = false,
    ) {
        val summary = attempt.summary()

        setCrashReportKey("fanbox_pop_last", summary)

        scope.launch {
            recordOnce("FANBOX PoP. $summary")
            sendLog(
                attempt.toLog(
                    minutesSinceLastPopSuccess = minutesSinceLastPopSuccess,
                    elapsedType = elapsedType,
                    isForced = isForced,
                ),
            )
        }
    }

    /** 確定拒否に対して強制再ログインを開始したかを Analytics へ送る。 */
    fun reportForceRelogin(
        result: String,
        failure: String,
        count: Int,
    ) {
        scope.launch {
            sendLog(
                PopLog.forceRelogin(
                    result = result,
                    failure = failure,
                    count = count,
                    isRetry = count >= 2,
                ),
            )
        }
    }

    private suspend fun recordOnce(message: String) {
        val isFirst = reportedSummariesMutex.withLock { reportedSummaries.add(message) }

        if (isFirst) recordDiagnostic(PopAttemptException(message))
    }

    // ログの送信先の設定より先に手続きが終わりうる。設定前に送ると失敗するため、設定を待ってから送る。
    private suspend fun sendLog(log: PopLog) {
        LogConfigurator.isConfigured.first { it }
        log.send()
    }
}

/** PoP の手続きの結果を、Crashlytics で同じ結果をまとめられるように記録する例外。 */
internal class PopAttemptException(message: String) : IllegalStateException(message)

/**
 * 手続きの結果の要約。
 *
 * `endpoint=post.info, required=verify, key=loaded, steps=challenge:200,verify:200, csrf_refreshed=false, failure=none, set_cookie=false, retry=200` の形にする。
 */
internal fun FanboxPopAttempt.summary(): String = listOf(
    "endpoint=$endpoint",
    "required=${requiredError.popLabel()}",
    "key=${keyState.name.lowercase()}",
    "steps=${stepsLabel(isErrorCodeIncluded = true)}",
    "csrf_refreshed=$isCsrfTokenRefreshed",
    "failure=${failure?.name?.lowercase() ?: "none"}",
    "set_cookie=$hasSetCookie",
    "retry=${retryStatusCode ?: "none"}",
).joinToString(", ")

private fun FanboxPopAttempt.toLog(
    minutesSinceLastPopSuccess: Int,
    elapsedType: String,
    isForced: Boolean,
): PopLog.Attempted = PopLog.attempted(
    endpoint = endpoint,
    required = requiredError.popLabel(),
    keyState = keyState.name.lowercase(),
    steps = stepsLabel(isErrorCodeIncluded = false).take(100),
    errorCode = steps.lastOrNull()?.rejectionErrorCode() ?: "none",
    isCsrfRefreshed = isCsrfTokenRefreshed,
    failure = failure?.name?.lowercase() ?: "none",
    retryStatus = retryStatusCode ?: 0,
    minutesSinceLastPopSuccess = minutesSinceLastPopSuccess,
    type = elapsedType,
    isForced = isForced,
)

private fun FanboxPopStepResult.rejectionErrorCode(): String? {
    if (isAccepted) return null

    return errorCode ?: when (error) {
        FanboxPopError.KEY_REGISTRATION_REQUIRED -> "pop_key_registration_required"
        FanboxPopError.SIGNATURE_REQUIRED -> "pop_signature_required"
        FanboxPopError.OTHER -> "other"
        null -> null
    }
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
    val errorLabel = error?.let { "/${errorCodeLabel ?: it.popLabel()}" }.orEmpty()

    return "$name:${statusCode ?: "none"}$errorLabel"
}

/** [FanboxPopError] をログ・要約用の短い表記（`register` / `verify` / `other`）へ変換する。 */
fun FanboxPopError.popLabel(): String = when (this) {
    FanboxPopError.KEY_REGISTRATION_REQUIRED -> "register"
    FanboxPopError.SIGNATURE_REQUIRED -> "verify"
    FanboxPopError.OTHER -> "other"
}
