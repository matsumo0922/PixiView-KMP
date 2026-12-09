package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyState
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult
import org.junit.Test
import kotlin.test.assertEquals

/** ログイン画面と投稿詳細で共有する PoP フォールバック判定と `mode` 抽出を検証するテスト。 */
class PopProbePolicyTest {

    @Test
    fun classifyPopAttemptForFallbackDistinguishesAcceptedRejectedAndIndeterminate() {
        val accepted = attemptOf(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.REGISTER_KEY, statusCode = 200, error = null),
            ),
        )
        val rejected401 = attemptOf(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.REGISTER_KEY, statusCode = 401, error = FanboxPopError.OTHER, errorCode = "general_error"),
            ),
        )
        val rejected403 = attemptOf(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 403, error = FanboxPopError.SIGNATURE_REQUIRED),
            ),
        )
        val keyUnavailable = attemptOf(
            keyState = FanboxPopKeyState.UNAVAILABLE,
            failure = FanboxPopFailure.KEY_UNAVAILABLE,
        )
        val networkFailure = attemptOf(failure = FanboxPopFailure.NETWORK)
        val timeoutFailure = attemptOf(failure = FanboxPopFailure.TIMEOUT)
        val csrfUnavailable = attemptOf(failure = FanboxPopFailure.CSRF_UNAVAILABLE)
        val serverError500 = attemptOf(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.REGISTER_KEY, statusCode = 500, error = null),
            ),
        )
        val rateLimited429 = attemptOf(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.REGISTER_KEY, statusCode = 429, error = null),
            ),
        )
        val challengeUnavailableAfterVerify403 = attemptOf(
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 403, error = FanboxPopError.SIGNATURE_REQUIRED),
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 503, error = null),
            ),
        )

        assertEquals(PopProbeResult.Accepted, classifyPopAttemptForFallback(accepted))
        assertEquals(PopProbeResult.Indeterminate, classifyPopAttemptForFallback(challengeUnavailableAfterVerify403))
        assertEquals(PopProbeResult.Rejected, classifyPopAttemptForFallback(rejected401))
        assertEquals(PopProbeResult.Rejected, classifyPopAttemptForFallback(rejected403))
        assertEquals(PopProbeResult.Rejected, classifyPopAttemptForFallback(keyUnavailable))
        assertEquals(PopProbeResult.Indeterminate, classifyPopAttemptForFallback(networkFailure))
        assertEquals(PopProbeResult.Indeterminate, classifyPopAttemptForFallback(timeoutFailure))
        assertEquals(PopProbeResult.Indeterminate, classifyPopAttemptForFallback(csrfUnavailable))
        assertEquals(PopProbeResult.Indeterminate, classifyPopAttemptForFallback(serverError500))
        assertEquals(PopProbeResult.Indeterminate, classifyPopAttemptForFallback(rateLimited429))
    }

    @Test
    fun extractPopModeLabelClassifiesQueryValues() {
        assertEquals("register", extractPopModeLabel("https://www.fanbox.cc/pop?mode=register&return_to=%2F"))
        assertEquals("verify", extractPopModeLabel("https://www.fanbox.cc/pop?return_to=%2F&mode=VERIFY#frag"))
        assertEquals("none", extractPopModeLabel("https://www.fanbox.cc/pop"))
        assertEquals("none", extractPopModeLabel("https://www.fanbox.cc/pop?mode="))
        assertEquals("other", extractPopModeLabel("https://www.fanbox.cc/pop?mode=custom"))
        assertEquals("none", extractPopModeLabel(null))
    }

    private fun attemptOf(
        keyState: FanboxPopKeyState = FanboxPopKeyState.CREATED,
        steps: List<FanboxPopStepResult> = emptyList(),
        failure: FanboxPopFailure? = null,
    ): FanboxPopAttempt = FanboxPopAttempt(
        endpoint = "login",
        requiredError = FanboxPopError.SIGNATURE_REQUIRED,
        keyState = keyState,
        isCsrfTokenRefreshed = false,
        steps = steps,
        failure = failure,
        hasSetCookie = false,
    )
}
