package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopFailure
import me.matsumo.fankt.fanbox.pop.FanboxPopFallbackResult
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyState
import me.matsumo.fankt.fanbox.pop.FanboxPopStep
import me.matsumo.fankt.fanbox.pop.FanboxPopStepResult
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * PoP の手続きの結果を、Crashlytics に記録する要約にする処理を検証するテスト。
 *
 * 要約から手順ごとの status と、拒否の応答が求めた PoP の種類を読めないと、直らなかったときに次の一手を決められない。
 */
class PopEventReporterTest {

    @Test
    fun acceptedVerificationIsSummarizedWithEachStepAndTheRetry() {
        val attempt = FanboxPopAttempt(
            endpoint = "post.info",
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            keyState = FanboxPopKeyState.LOADED,
            isCsrfTokenRefreshed = false,
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 403, error = FanboxPopError.KEY_REGISTRATION_REQUIRED),
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.REGISTER_KEY, statusCode = 200, error = null),
            ),
            failure = null,
            hasSetCookie = true,
            retryStatusCode = 200,
        )

        assertEquals(
            expected = "endpoint=post.info, required=verify, key=loaded, " +
                "steps=challenge:200,verify:403/register,challenge:200,register:200, csrf_refreshed=false, failure=none, set_cookie=true, retry=200, fallback=none",
            actual = attempt.summary(),
        )
    }

    @Test
    fun procedureWithoutResponseIsSummarizedWithItsFailure() {
        val attempt = FanboxPopAttempt(
            endpoint = "post.info",
            requiredError = FanboxPopError.KEY_REGISTRATION_REQUIRED,
            keyState = FanboxPopKeyState.CREATED,
            isCsrfTokenRefreshed = true,
            steps = listOf(FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = null, error = null)),
            failure = FanboxPopFailure.NETWORK,
            hasSetCookie = false,
        )

        assertEquals(
            expected = "endpoint=post.info, required=register, key=created, steps=challenge:none, csrf_refreshed=true, failure=network, set_cookie=false, retry=none, fallback=none",
            actual = attempt.summary(),
        )
    }

    @Test
    fun rejectionWithoutPopErrorIsSummarizedWithItsErrorCode() {
        val attempt = FanboxPopAttempt(
            endpoint = "post.info",
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            keyState = FanboxPopKeyState.CREATED,
            isCsrfTokenRefreshed = false,
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(
                    step = FanboxPopStep.REGISTER_KEY,
                    statusCode = 401,
                    error = FanboxPopError.OTHER,
                    errorCode = "general_error",
                ),
            ),
            failure = null,
            hasSetCookie = true,
        )

        assertEquals(
            expected = "endpoint=post.info, required=verify, key=created, steps=challenge:200,register:401/code=general_error, csrf_refreshed=false, failure=none, set_cookie=true, retry=none, fallback=none",
            actual = attempt.summary(),
        )
    }

    @Test
    fun fallbackReportIsIncludedInSummary() {
        val attempt = FanboxPopAttempt(
            endpoint = "post.info",
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            keyState = FanboxPopKeyState.LOADED,
            isCsrfTokenRefreshed = false,
            steps = listOf(
                FanboxPopStepResult(FanboxPopStep.CREATE_CHALLENGE, statusCode = 200, error = null),
                FanboxPopStepResult(FanboxPopStep.VERIFY_SIGNATURE, statusCode = 401, error = FanboxPopError.OTHER, errorCode = "general_error"),
            ),
            failure = null,
            hasSetCookie = false,
            retryStatusCode = 200,
            fallback = FanboxPopFallbackResult.SUCCEEDED,
        )
        val report = PopFallbackReport(
            outcome = PopFallbackOutcome.Returned,
            popDb = PopIndexedDbState.Present,
            steps = listOf(
                PopFallbackStep("challenge", 200),
                PopFallbackStep("verify", 200),
            ),
            lastPath = "/creators/find",
            isCookieChanged = true,
            elapsedSeconds = 12,
        )

        assertEquals(
            expected = "endpoint=post.info, required=verify, key=loaded, " +
                "steps=challenge:200,verify:401/code=general_error, csrf_refreshed=false, failure=none, set_cookie=false, retry=200, " +
                "fallback=succeeded, fb_outcome=returned, fb_pop_db=true, fb_steps=challenge:200,verify:200, fb_last_path=/creators/find, fb_cookie_changed=true",
            actual = attempt.summary(report),
        )
    }

    @Test
    fun fallbackSuppressionTriggersOnlyWhenRetryFailsAfterFallbackSuccess() {
        val base = FanboxPopAttempt(
            endpoint = "post.info",
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            keyState = FanboxPopKeyState.LOADED,
            isCsrfTokenRefreshed = false,
            steps = emptyList(),
            failure = null,
            hasSetCookie = false,
            fallback = FanboxPopFallbackResult.SUCCEEDED,
        )

        assertTrue(shouldSuppressPopFallback(base.copy(retryStatusCode = 403)))
        assertFalse(shouldSuppressPopFallback(base.copy(retryStatusCode = null)))
        assertFalse(shouldSuppressPopFallback(base.copy(retryStatusCode = 500)))
        assertFalse(shouldSuppressPopFallback(base.copy(retryStatusCode = 200)))
        assertFalse(shouldSuppressPopFallback(base.copy(fallback = FanboxPopFallbackResult.FAILED, retryStatusCode = 403)))
    }
}
