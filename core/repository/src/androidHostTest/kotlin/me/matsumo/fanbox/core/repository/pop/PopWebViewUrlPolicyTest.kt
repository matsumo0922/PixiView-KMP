package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** PoP 予備手続き WebView の URL 判定と記録用サニタイズを検証するテスト。 */
class PopWebViewUrlPolicyTest {

    @Test
    fun popFallbackUrlUsesModeAndReturnTo() {
        assertEquals(
            "https://www.fanbox.cc/pop?mode=verify&return_to=https%3A%2F%2Fwww.fanbox.cc%2Fcreators%2Ffind",
            popFallbackUrlOf(FanboxPopError.SIGNATURE_REQUIRED),
        )
        assertEquals(
            "https://www.fanbox.cc/pop?mode=register&return_to=https%3A%2F%2Fwww.fanbox.cc%2Fcreators%2Ffind",
            popFallbackUrlOf(FanboxPopError.KEY_REGISTRATION_REQUIRED),
        )
    }

    @Test
    fun fanboxPopUrlMatchesPopPathOnly() {
        assertTrue(isFanboxPopUrl("https://www.fanbox.cc/pop"))
        assertTrue(isFanboxPopUrl("https://www.fanbox.cc/pop?mode=verify"))
        assertTrue(isFanboxPopUrl("https://fanbox.cc/pop/verify"))
        assertFalse(isFanboxPopUrl("https://www.fanbox.cc/popular"))
        assertFalse(isFanboxPopUrl("https://www.fanbox.cc/creators/find"))
        assertFalse(isFanboxPopUrl("https://example.com/pop"))
        assertFalse(isFanboxPopUrl(null))
    }

    @Test
    fun evaluatePopWebViewUrlDistinguishesReturnLogoutAndPop() {
        assertNull(evaluatePopWebViewUrl("https://www.fanbox.cc/pop?mode=verify").outcome)
        assertEquals(PopFallbackOutcome.Returned, evaluatePopWebViewUrl("https://www.fanbox.cc/creators/find").outcome)
        assertEquals(PopFallbackOutcome.Returned, evaluatePopWebViewUrl("https://www.fanbox.cc/creators/find?x=1").outcome)
        assertEquals(PopFallbackOutcome.UnexpectedPage, evaluatePopWebViewUrl("https://www.fanbox.cc/").outcome)
        assertEquals(PopFallbackOutcome.UnexpectedPage, evaluatePopWebViewUrl("https://www.fanbox.cc/manage").outcome)
        assertNull(evaluatePopWebViewUrl("https://www.fanbox.cc/login").outcome)
        assertNull(evaluatePopWebViewUrl("https://accounts.pixiv.net/login").outcome)
        assertNull(evaluatePopWebViewUrl("https://oauth.secure.pixiv.net/auth/login").outcome)
        assertEquals(PopFallbackOutcome.LoginRedirect, evaluatePopWebViewUrl("https://www.fanbox.cc/logout?return_to=foo").outcome)
        assertNull(evaluatePopWebViewUrl("https://challenges.cloudflare.com/turnstile").outcome)
    }

    @Test
    fun evaluatePopWebViewUrlKeepsSheetOpenDuringLoginFlowUntilReturn() {
        val initial = PopWebViewNavigationState()
        val atPop = evaluatePopWebViewUrl("https://www.fanbox.cc/pop?mode=register", initial)
        assertFalse(atPop.hasVisitedLogin)
        assertFalse(atPop.isOnLoginFlow)
        assertNull(atPop.outcome)

        val atFanboxLogin = evaluatePopWebViewUrl("https://www.fanbox.cc/login?return_to=%2Fpop", atPop)
        assertTrue(atFanboxLogin.hasVisitedLogin)
        assertTrue(atFanboxLogin.isOnLoginFlow)
        assertNull(atFanboxLogin.outcome)

        val atPixivAccounts = evaluatePopWebViewUrl("https://accounts.pixiv.net/login", atFanboxLogin)
        assertTrue(atPixivAccounts.hasVisitedLogin)
        assertTrue(atPixivAccounts.isOnLoginFlow)
        assertNull(atPixivAccounts.outcome)

        val atIntermediateFanboxRoot = evaluatePopWebViewUrl("https://www.fanbox.cc/", atPixivAccounts)
        assertTrue(atIntermediateFanboxRoot.hasVisitedLogin)
        assertTrue(atIntermediateFanboxRoot.isOnLoginFlow)
        assertNull(atIntermediateFanboxRoot.outcome)

        val backAtPop = evaluatePopWebViewUrl("https://www.fanbox.cc/pop?mode=register", atIntermediateFanboxRoot)
        assertTrue(backAtPop.hasVisitedLogin)
        assertFalse(backAtPop.isOnLoginFlow)
        assertNull(backAtPop.outcome)

        val returned = evaluatePopWebViewUrl("https://www.fanbox.cc/creators/find", backAtPop)
        assertTrue(returned.hasVisitedLogin)
        assertFalse(returned.isOnLoginFlow)
        assertEquals(PopFallbackOutcome.Returned, returned.outcome)
    }

    @Test
    fun accountVerificationAndCookieResetPoliciesBehaveAsExpected() {
        assertTrue(shouldResetCookiesOnPopFallback(viaLogin = true, isSessionChanged = true))
        assertFalse(shouldResetCookiesOnPopFallback(viaLogin = true, isSessionChanged = false))
        assertFalse(shouldResetCookiesOnPopFallback(viaLogin = false, isSessionChanged = true))

        assertEquals(
            expected = PopFallbackAccountVerification.Mismatch,
            actual = verifyPopFallbackAccount(expectedUserId = UserId(100L), actualUserId = UserId(200L)),
        )
        assertEquals(
            expected = PopFallbackAccountVerification.VerificationFailed,
            actual = verifyPopFallbackAccount(expectedUserId = UserId(100L), actualUserId = null),
        )
        assertEquals(
            expected = PopFallbackAccountVerification.Matched,
            actual = verifyPopFallbackAccount(expectedUserId = UserId(100L), actualUserId = UserId(100L)),
        )
        assertEquals(
            expected = PopFallbackAccountVerification.Matched,
            actual = verifyPopFallbackAccount(expectedUserId = null, actualUserId = UserId(200L)),
        )
        assertEquals(
            expected = PopFallbackAccountVerification.Matched,
            actual = verifyPopFallbackAccount(expectedUserId = null, actualUserId = null),
        )
    }

    @Test
    fun fallbackReportRequiresAcceptedKeyStepWhenObserved() {
        val acceptedKeyStep = PopFallbackReport(
            outcome = PopFallbackOutcome.Returned,
            steps = listOf(PopFallbackStep("challenge", 200), PopFallbackStep("verify", 200)),
        )
        val rejectedKeyStep = PopFallbackReport(
            outcome = PopFallbackOutcome.Returned,
            steps = listOf(PopFallbackStep("challenge", 200), PopFallbackStep("verify", 401, "general_error")),
        )
        val unobservedSteps = PopFallbackReport(
            outcome = PopFallbackOutcome.Returned,
            steps = emptyList(),
        )
        val unexpectedPage = PopFallbackReport(
            outcome = PopFallbackOutcome.UnexpectedPage,
            steps = listOf(PopFallbackStep("verify", 200)),
        )

        assertTrue(acceptedKeyStep.isFallbackSucceeded)
        assertFalse(rejectedKeyStep.isFallbackSucceeded)
        assertTrue(unobservedSteps.isFallbackSucceeded)
        assertFalse(unexpectedPage.isFallbackSucceeded)
    }

    @Test
    fun sanitizePopLastPathRedactsUnknownPathsAndQueries() {
        assertEquals("none", sanitizePopLastPath(null))
        assertEquals("/pop", sanitizePopLastPath("https://www.fanbox.cc/pop?mode=verify&return_to=secret"))
        assertEquals("/creators/find", sanitizePopLastPath("https://www.fanbox.cc/creators/find?foo=bar"))
        assertEquals("/", sanitizePopLastPath("https://www.fanbox.cc/"))
        assertEquals("/login", sanitizePopLastPath("https://accounts.pixiv.net/login?return_to=abc"))
        assertEquals("other", sanitizePopLastPath("https://www.fanbox.cc/@creator/posts/12345"))
    }

    @Test
    fun sanitizePopErrorCodeKeepsOnlyKnownShape() {
        assertNull(sanitizePopErrorCode(null))
        assertNull(sanitizePopErrorCode(""))
        assertEquals("general_error", sanitizePopErrorCode("general_error"))
        assertEquals("other", sanitizePopErrorCode("user123"))
        assertEquals("other", sanitizePopErrorCode("secret token"))
    }
}
