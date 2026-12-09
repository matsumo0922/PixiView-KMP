package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult

/** アプリ側 PoP 試行結果のフォールバック判定区分。 */
enum class PopProbeResult(val label: String) {
    /** アプリの手続きが受け入れられた。 */
    Accepted("accepted"),

    /** サーバーから確定した拒否を受けた、または端末の鍵が利用できない。 */
    Rejected("rejected"),

    /** 通信失敗・タイムアウト・一時障害などで判断できない。 */
    Indeterminate("indeterminate"),
}

/**
 * [FanboxPopAttempt] の結果から、WebView `/pop` や強制再ログインへ進むべきかを分類する。
 *
 * - 受け入れ済みなら [PopProbeResult.Accepted]
 * - `KEY_UNAVAILABLE`、または試行を終えたステップ（最後のステップ）が鍵のステップ
 *   （`REGISTER_KEY` / `VERIFY_SIGNATURE`）の確定した拒否（HTTP 400 / 401 / 403）なら [PopProbeResult.Rejected]
 * - 通信失敗・タイムアウト・CSRF 未取得・5xx・429 などは [PopProbeResult.Indeterminate]。
 *   verify の拒否のあと register 前の challenge が 429 / 5xx で止まった場合のように、
 *   途中の鍵のステップが拒否されていても、最後のステップが鍵のステップでなければ判断できないものとして扱う
 */
fun classifyPopAttemptForFallback(attempt: FanboxPopAttempt): PopProbeResult {
    if (attempt.isAccepted) return PopProbeResult.Accepted
    if (attempt.failure == FanboxPopFailure.KEY_UNAVAILABLE) return PopProbeResult.Rejected
    if (attempt.failure != null) return PopProbeResult.Indeterminate

    val lastStep = attempt.steps.lastOrNull() ?: return PopProbeResult.Indeterminate
    val isKeyStep = lastStep.step == FanboxPopStep.REGISTER_KEY || lastStep.step == FanboxPopStep.VERIFY_SIGNATURE
    val isDefiniteRejection = isKeyStep && lastStep.statusCode in setOf(400, 401, 403)

    return if (isDefiniteRejection) PopProbeResult.Rejected else PopProbeResult.Indeterminate
}

/** `/pop` の URL から `mode` クエリを取り出し、`register` / `verify` / `none` / `other` へ分類する。 */
fun extractPopModeLabel(url: String?): String {
    if (url.isNullOrBlank()) return "none"

    val query = url
        .substringAfter('?', missingDelimiterValue = "")
        .substringBefore('#')
    if (query.isEmpty()) return "none"

    val rawMode = query
        .split('&')
        .firstOrNull { param -> param.startsWith("mode=") }
        ?.substringAfter('=', missingDelimiterValue = "")
        ?.trim()
        ?.lowercase()
        .orEmpty()

    return when (rawMode) {
        "" -> "none"
        "register" -> "register"
        "verify" -> "verify"
        else -> "other"
    }
}

/** [FanboxPopAttempt] の手順を `pop_attempted` と同じ形式（100 文字以内）で表す。 */
fun FanboxPopAttempt.probeStepsLabel(): String {
    if (steps.isEmpty()) return "none"

    return steps
        .joinToString(",") { step -> step.formatStepLabel() }
        .take(100)
}

/** [FanboxPopAttempt] の最後の鍵ステップの `error_code`（無ければ `"none"`）を返す。 */
fun FanboxPopAttempt.probeErrorCode(): String {
    val lastKeyStep = steps.lastOrNull { step ->
        step.step == FanboxPopStep.REGISTER_KEY || step.step == FanboxPopStep.VERIFY_SIGNATURE
    } ?: return "none"

    return lastKeyStep.errorCode
        ?: lastKeyStep.error?.popLabel()
        ?: "none"
}

/** WebView で観測した `pop.*` 手順をログ用の文字列（100 文字以内）で表す。 */
fun List<PopFallbackStep>.webStepsLabel(): String {
    if (isEmpty()) return "none"

    return joinToString(",") { step -> step.label(isErrorCodeIncluded = false) }.take(100)
}

/** WebView で観測した最後の鍵ステップの `error_code`（無ければ `"none"`）を返す。 */
fun List<PopFallbackStep>.webErrorCode(): String {
    val lastKeyStep = lastOrNull { step -> step.step == "register" || step.step == "verify" }

    return lastKeyStep?.errorCode ?: "none"
}

private fun FanboxPopStepResult.formatStepLabel(): String {
    val name = when (step) {
        FanboxPopStep.CREATE_CHALLENGE -> "challenge"
        FanboxPopStep.REGISTER_KEY -> "register"
        FanboxPopStep.VERIFY_SIGNATURE -> "verify"
    }
    val errorLabel = error?.let { "/${it.popLabel()}" }.orEmpty()

    return "$name:${statusCode ?: "none"}$errorLabel"
}
