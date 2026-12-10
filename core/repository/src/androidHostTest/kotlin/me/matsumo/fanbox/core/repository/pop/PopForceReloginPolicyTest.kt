package me.matsumo.fanbox.core.repository.pop

import kotlinx.coroutines.runBlocking
import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyState
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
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
            decideForcePopRelogin(attempt = rejectedRegister, isSuppressed = false),
        )

        val keyUnavailable = attempt(failure = FanboxPopFailure.KEY_UNAVAILABLE)
        assertEquals(
            ForcePopReloginDecision.Trigger(failureKind = "key_unavailable"),
            decideForcePopRelogin(attempt = keyUnavailable, isSuppressed = false),
        )

        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = null, isSuppressed = false),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = attempt(failure = FanboxPopFailure.NETWORK), isSuppressed = false),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(attempt = attempt(failure = FanboxPopFailure.TIMEOUT), isSuppressed = false),
        )
        assertEquals(
            ForcePopReloginDecision.Ignore,
            decideForcePopRelogin(
                attempt = attempt(
                    steps = listOf(FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 500, error = null)),
                ),
                isSuppressed = false,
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
            decideForcePopRelogin(attempt = challengeUnavailableAfterVerify403, isSuppressed = false),
        )
    }

    @Test
    fun decideForcePopReloginSuppressesWhileSuppressionIsActive() {
        val rejectedVerify = attempt(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 401, error = FanboxPopError.OTHER),
            ),
        )

        assertEquals(
            ForcePopReloginDecision.Suppress(failureKind = "verify_401"),
            decideForcePopRelogin(attempt = rejectedVerify, isSuppressed = true),
        )
    }

    @Test
    fun rejectionOutsidePostDetailStartsRelogin() {
        val state = ReloginState()

        runBlocking { state.handle(rejectedAttempt(endpoint = "creator.list")) }

        assertEquals(listOf("triggered" to "verify_401"), state.logs)
        assertEquals(1, state.starts)
    }

    @Test
    fun rejectionAfterOneHourStartsReloginWithoutAnInterveningSuccess() {
        val completedAt = Instant.parse("2026-12-10T00:00:00Z")
        val state = ReloginState(
            completedAt = completedAt,
            now = completedAt + 1.hours + 1.milliseconds,
        )

        runBlocking { state.handle(rejectedAttempt(endpoint = "creator.list")) }

        assertEquals(listOf("triggered" to "verify_401"), state.logs)
        assertEquals(1, state.starts)
    }

    @Test
    fun rejectionWithinOneHourIsSuppressedEvenAfterAcceptance() {
        val completedAt = Instant.parse("2026-12-10T00:00:00Z")
        val state = ReloginState(
            completedAt = completedAt,
            now = completedAt + 1.hours - 1.milliseconds,
        )
        val accepted = attempt(
            steps = listOf(FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 200, error = null)),
        )

        runBlocking {
            state.handle(accepted)
            state.handle(rejectedAttempt(endpoint = "creator.list"))
        }

        assertEquals(listOf("suppressed" to "verify_401"), state.logs)
        assertEquals(0, state.starts)
    }

    @Test
    fun rejectedReloginStartIsReportedWithoutCountingItAsStarted() {
        val state = ReloginState(canStart = false)

        runBlocking { state.handle(rejectedAttempt(endpoint = "creator.list")) }

        assertEquals(listOf("not_started" to "verify_401"), state.logs)
        assertEquals(0, state.starts)
    }

    /** 強制再ログインの開始とログを記録するテスト用の状態。 */
    private class ReloginState(
        private val completedAt: Instant? = null,
        private val now: Instant = Instant.parse("2026-12-10T01:00:00Z"),
        private val canStart: Boolean = true,
    ) {
        var starts = 0
            private set
        val logs = mutableListOf<Pair<String, String>>()

        suspend fun handle(attempt: FanboxPopAttempt) = handlePopAttemptForForceRelogin(
            attempt = attempt,
            readSuppression = {
                isWithinForcePopReloginSuppressionWindow(
                    completedAtEpochMillis = completedAt?.toEpochMilliseconds(),
                    now = now,
                )
            },
            startRelogin = {
                if (canStart) starts++
                canStart
            },
            report = { result, failure -> logs.add(result to failure) },
        )
    }

    private fun rejectedAttempt(endpoint: String) = attempt(
        endpoint = endpoint,
        steps = listOf(FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 401, error = FanboxPopError.OTHER)),
    )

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
