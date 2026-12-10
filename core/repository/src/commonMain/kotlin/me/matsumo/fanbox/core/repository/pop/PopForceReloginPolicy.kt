package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** 自動 PoP の試行後に強制再ログインを行うかどうかの判定結果。 */
sealed interface ForcePopReloginDecision {
    /** 強制 PoP オプションを立てて再ログインへ遷移する。 */
    data class Trigger(val failureKind: String) : ForcePopReloginDecision

    /** 強制 PoP ログイン完了から 1 時間未満のため、再ログインを抑止する。 */
    data class Suppress(val failureKind: String) : ForcePopReloginDecision

    /** 通信失敗・タイムアウト・抑止中・不明な結果のため強制再ログインは行わない。 */
    data object Ignore : ForcePopReloginDecision
}

/**
 * [attempt] と現在のセッション状態から、強制再ログインを発動・抑止・見送りのいずれにするか判定する。
 *
 * 発動対象は [classifyPopAttemptForFallback] が [PopProbeResult.Rejected] になる確定拒否および
 * `KEY_UNAVAILABLE` のみとし、試行が存在しない場合（クールダウン抑止中など）や通信失敗・タイムアウトでは
 * [ForcePopReloginDecision.Ignore] を返す。
 */
fun decideForcePopRelogin(
    attempt: FanboxPopAttempt?,
    isSuppressed: Boolean,
): ForcePopReloginDecision {
    if (attempt == null) return ForcePopReloginDecision.Ignore
    if (classifyPopAttemptForFallback(attempt) != PopProbeResult.Rejected) return ForcePopReloginDecision.Ignore

    val failureKind = popFailureKindLabel(attempt)

    return if (isSuppressed) {
        ForcePopReloginDecision.Suppress(failureKind = failureKind)
    } else {
        ForcePopReloginDecision.Trigger(failureKind = failureKind)
    }
}

/** 強制 PoP ログインの完了から 1 時間未満なら強制再ログインを抑止する。 */
@OptIn(ExperimentalTime::class)
internal fun isWithinForcePopReloginSuppressionWindow(completedAtEpochMillis: Long?, now: Instant): Boolean {
    if (completedAtEpochMillis == null) return false

    val completedAt = Instant.fromEpochMilliseconds(completedAtEpochMillis)

    return now - completedAt < 1.hours
}

/** 確定した拒否を強制再ログインの判定へ渡し、発動または抑止の結果を記録する。 */
internal suspend fun handlePopAttemptForForceRelogin(
    attempt: FanboxPopAttempt,
    readSuppression: suspend () -> Boolean?,
    startRelogin: suspend () -> Boolean,
    report: suspend (result: String, failureKind: String) -> Unit,
) {
    if (attempt.isAccepted) return

    val suppression = readSuppression()
    val decision = decideForcePopRelogin(
        attempt = attempt,
        isSuppressed = suppression == true,
    )

    when (decision) {
        is ForcePopReloginDecision.Trigger -> {
            val isStarted = suppression != null && startRelogin()
            report(
                if (isStarted) "triggered" else "not_started",
                decision.failureKind,
            )
        }

        is ForcePopReloginDecision.Suppress -> report(
            "suppressed",
            decision.failureKind,
        )

        ForcePopReloginDecision.Ignore -> Unit
    }
}

/** 強制再ログインの根拠になった失敗をログ用の区分名へ変換する。 */
fun popFailureKindLabel(attempt: FanboxPopAttempt): String {
    if (attempt.failure == FanboxPopFailure.KEY_UNAVAILABLE) return "key_unavailable"

    // 判定（classifyPopAttemptForFallback）と同じく、試行を終えたステップから区分を作る
    val lastStep = attempt.steps.lastOrNull() ?: return "other"
    val stepName = when (lastStep.step) {
        FanboxPopStep.REGISTER_KEY -> "register"
        FanboxPopStep.VERIFY_SIGNATURE -> "verify"
        FanboxPopStep.CREATE_CHALLENGE -> return "other"
    }
    val statusCode = lastStep.statusCode ?: return "other"

    return "${stepName}_$statusCode"
}

/** 最後に PoP が成功した時刻から現在までの経過分を返す。未記録なら `-1`。 */
fun minutesSinceLastPopSuccess(
    lastSuccessEpochMillis: Long?,
    nowEpochMillis: Long,
): Int {
    if (lastSuccessEpochMillis == null) return -1

    val elapsedMillis = (nowEpochMillis - lastSuccessEpochMillis).coerceAtLeast(0L)

    return (elapsedMillis / 60_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

/** 最後に PoP が成功してからの経過分を GA4 分析用のバケット名へ分類する。 */
fun popSuccessElapsedBucket(minutesSinceLastPopSuccess: Int): String = when {
    minutesSinceLastPopSuccess < 0 -> "never"
    minutesSinceLastPopSuccess < 60 -> "lt_1h"
    minutesSinceLastPopSuccess < 360 -> "1h_6h"
    minutesSinceLastPopSuccess < 1_440 -> "6h_24h"
    minutesSinceLastPopSuccess < 10_080 -> "1d_7d"
    else -> "gt_7d"
}
