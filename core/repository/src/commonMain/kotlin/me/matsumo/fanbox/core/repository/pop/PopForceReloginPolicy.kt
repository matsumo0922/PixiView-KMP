package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopStep

/** 連番付きで記録する PoP 試行履歴の 1 件。 */
data class PopAttemptRecord(
    val seq: Long,
    val attempt: FanboxPopAttempt,
)

/**
 * 最近の PoP 試行を単調増加の連番付きで保持する不変履歴。
 *
 * 画面側がリクエスト開始前の [lastSeq] を記録し、失敗後に [findLatestAfter] で照合することで、
 * 別の endpoint のイベントや、クールダウン抑止中に残った過去の試行と混ざることを防ぐ。
 */
data class PopAttemptHistory(
    val lastSeq: Long = 0L,
    val records: List<PopAttemptRecord> = emptyList(),
) {
    /** [attempt] に新しい連番を振って末尾へ追加する。古い履歴は [maxSize] 件まで切り詰める。 */
    fun append(
        attempt: FanboxPopAttempt,
        maxSize: Int = 32,
    ): PopAttemptHistory {
        val nextSeq = lastSeq + 1L
        val nextRecords = (records + PopAttemptRecord(seq = nextSeq, attempt = attempt)).takeLast(maxSize)

        return PopAttemptHistory(
            lastSeq = nextSeq,
            records = nextRecords,
        )
    }

    /** [afterSeq] より後に記録された [endpoint] 向けの最新の試行を返す。該当が無ければ `null`。 */
    fun findLatestAfter(
        afterSeq: Long,
        endpoint: String,
    ): FanboxPopAttempt? = records
        .lastOrNull { record -> record.seq > afterSeq && record.attempt.endpoint == endpoint }
        ?.attempt
}

/** 投稿詳細の `post.info` 失敗時に強制再ログインを行うかどうかの判定結果。 */
sealed interface ForcePopReloginDecision {
    /** 強制 PoP オプションを立てて再ログインへ遷移する。 */
    data class Trigger(val failureKind: String) : ForcePopReloginDecision

    /** 強制 PoP ログイン済みセッションでの再発のため、ループ防止として抑止する。 */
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
    isCompletedForSession: Boolean,
): ForcePopReloginDecision {
    if (attempt == null) return ForcePopReloginDecision.Ignore
    if (classifyPopAttemptForFallback(attempt) != PopProbeResult.Rejected) return ForcePopReloginDecision.Ignore

    val failureKind = popFailureKindLabel(attempt)

    return if (isCompletedForSession) {
        ForcePopReloginDecision.Suppress(failureKind = failureKind)
    } else {
        ForcePopReloginDecision.Trigger(failureKind = failureKind)
    }
}

/** 強制再ログインの根拠になった失敗をログ用の区分名へ変換する。 */
fun popFailureKindLabel(attempt: FanboxPopAttempt): String {
    if (attempt.failure == FanboxPopFailure.KEY_UNAVAILABLE) return "key_unavailable"

    val lastKeyStep = attempt.steps.lastOrNull { step ->
        step.step == FanboxPopStep.REGISTER_KEY || step.step == FanboxPopStep.VERIFY_SIGNATURE
    } ?: return "other"
    val stepName = when (lastKeyStep.step) {
        FanboxPopStep.REGISTER_KEY -> "register"
        FanboxPopStep.VERIFY_SIGNATURE -> "verify"
        FanboxPopStep.CREATE_CHALLENGE -> return "other"
    }
    val statusCode = lastKeyStep.statusCode ?: return "other"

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
