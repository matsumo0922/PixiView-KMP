package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyState
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PopForceReloginPolicyTest {

    @Test
    fun decideForcePopReloginTriggersOnlyOnDefiniteRejectionOrKeyUnavailable() {
        val rejectedRegister = attempt(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.REGISTER_KEY, statusCode = 403, error = FanboxPopError.OTHER),
            ),
        )
        assertEquals(
            ForcePopReloginDecision.Trigger(failureKind = "register_403"),
            decideForcePopRelogin(attempt = rejectedRegister, isCompletedForSession = false),
        )

        val keyUnavailable = attempt(failure = FanboxPopFailure.KEY_UNAVAILABLE)
        assertEquals(
            ForcePopReloginDecision.Trigger(failureKind = "key_unavailable"),
            decideForcePopRelogin(attempt = keyUnavailable, isCompletedForSession = false),
        )

        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = null, isCompletedForSession = false),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = attempt(failure = FanboxPopFailure.NETWORK), isCompletedForSession = false),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = attempt(failure = FanboxPopFailure.TIMEOUT), isCompletedForSession = false),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(
                attempt = attempt(
                    steps = listOf(FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 500, error = null)),
                ),
                isCompletedForSession = false,
            ),
        )

        // verify の拒否のあと、register 前の challenge が一時障害で止まった場合は、確定した拒否として扱わない
        val challengeUnavailableAfterVerify403 = attempt(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 403, error = FanboxPopError.SIGNATURE_REQUIRED),
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 503, error = null),
            ),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = challengeUnavailableAfterVerify403, isCompletedForSession = false),
        )
    }

    @Test
    fun decideForcePopReloginSuppressesWhenAlreadyCompletedForCurrentSession() {
        val rejectedVerify = attempt(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 401, error = FanboxPopError.OTHER),
            ),
        )

        assertEquals(
            ForcePopReloginDecision.Suppress(failureKind = "verify_401"),
            decideForcePopRelogin(attempt = rejectedVerify, isCompletedForSession = true),
        )
    }

    @Test
    fun popAttemptHistoryMatchesOnlyEventsAfterSeqAndSameEndpoint() {
        val firstPost = attempt(endpoint = "post.info")
        val otherEndpoint = attempt(endpoint = "creator.list")
        val secondPost = attempt(
            endpoint = "post.info",
            failure = FanboxPopFailure.KEY_UNAVAILABLE,
        )

        val historyAfterFirst = PopAttemptHistory().append(firstPost)
        val seqBeforeSecondFetch = historyAfterFirst.lastSeq
        val historyAfterOther = historyAfterFirst.append(otherEndpoint)

        assertNull(historyAfterOther.findLatestAfter(afterSeq = seqBeforeSecondFetch, endpoint = "post.info"))

        val historyAfterSecond = historyAfterOther.append(secondPost)
        assertEquals(
            secondPost,
            historyAfterSecond.findLatestAfter(afterSeq = seqBeforeSecondFetch, endpoint = "post.info"),
        )
    }

    @Test
    fun minutesSinceLastPopSuccessHandlesMissingNegativeAndElapsedValues() {
        assertEquals(-1, minutesSinceLastPopSuccess(lastSuccessEpochMillis = null, nowEpochMillis = 600_000L))
        assertEquals(0, minutesSinceLastPopSuccess(lastSuccessEpochMillis = 600_000L, nowEpochMillis = 500_000L))
        assertEquals(12, minutesSinceLastPopSuccess(lastSuccessEpochMillis = 100_000L, nowEpochMillis = 820_000L))
    }

    @Test
    fun popSuccessElapsedBucketClassifiesAllBoundaries() {
        assertEquals("never", popSuccessElapsedBucket(-1))
        assertEquals("lt_1h", popSuccessElapsedBucket(0))
        assertEquals("lt_1h", popSuccessElapsedBucket(59))
        assertEquals("1h_6h", popSuccessElapsedBucket(60))
        assertEquals("1h_6h", popSuccessElapsedBucket(359))
        assertEquals("6h_24h", popSuccessElapsedBucket(360))
        assertEquals("6h_24h", popSuccessElapsedBucket(1_439))
        assertEquals("1d_7d", popSuccessElapsedBucket(1_440))
        assertEquals("1d_7d", popSuccessElapsedBucket(10_079))
        assertEquals("gt_7d", popSuccessElapsedBucket(10_080))
    }

    private fun attempt(
        endpoint: String = "post.info",
        steps: List<FanboxPopStepResult> = emptyList(),
        failure: FanboxPopFailure? = null,
    ): FanboxPopAttempt = FanboxPopAttempt(
        endpoint = endpoint,
        requiredError = FanboxPopError.SIGNATURE_REQUIRED,
        keyState = FanboxPopKeyState.LOADED,
        isCsrfTokenRefreshed = false,
        steps = steps,
        failure = failure,
        hasSetCookie = false,
    )
}
