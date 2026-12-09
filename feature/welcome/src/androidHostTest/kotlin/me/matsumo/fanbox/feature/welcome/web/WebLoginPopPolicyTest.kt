package me.matsumo.fanbox.feature.welcome.web

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ログイン画面の `/pop` 遷移に対する `mode` 抽出と通す・抑止の判定を検証するテスト。 */
class WebLoginPopPolicyTest {

    @Test
    fun extractPopModeClassifiesKnownAndUnknownValues() {
        assertEquals(WebLoginPopMode.Register, extractPopMode("https://www.fanbox.cc/pop?mode=register&return_to=%2F"))
        assertEquals(WebLoginPopMode.Verify, extractPopMode("https://www.fanbox.cc/pop?return_to=%2F&mode=verify"))
        assertEquals(WebLoginPopMode.Verify, extractPopMode("https://www.fanbox.cc/pop?mode=VERIFY#top"))
        assertEquals(WebLoginPopMode.None, extractPopMode("https://www.fanbox.cc/pop"))
        assertEquals(WebLoginPopMode.None, extractPopMode("https://www.fanbox.cc/pop?mode="))
        assertEquals(WebLoginPopMode.Other, extractPopMode("https://www.fanbox.cc/pop?mode=unknown"))
        assertEquals(WebLoginPopMode.None, extractPopMode(null))
    }

    @Test
    fun decideWebLoginPopActionAllowsOnlyVerifyWithoutAppKey() {
        val verifyUrl = "https://www.fanbox.cc/pop?mode=verify&return_to=%2Fcreators%2Ffind"
        val registerUrl = "https://www.fanbox.cc/pop?mode=register&return_to=%2Fcreators%2Ffind"
        val plainUrl = "https://www.fanbox.cc/pop"

        val allowed = decideWebLoginPopAction(
            url = verifyUrl,
            hasAppKey = false,
            state = WebLoginPopState(),
        )
        assertEquals(WebLoginPopAction.Allow, allowed.action)
        assertEquals(WebLoginPopMode.Verify, allowed.mode)
        assertTrue(allowed.nextState.hasHandledPop)
        assertTrue(allowed.nextState.isPopAllowed)

        val blockedWithKey = decideWebLoginPopAction(
            url = verifyUrl,
            hasAppKey = true,
            state = WebLoginPopState(),
        )
        assertEquals(WebLoginPopAction.Block, blockedWithKey.action)
        assertFalse(blockedWithKey.nextState.isPopAllowed)

        val blockedRegister = decideWebLoginPopAction(
            url = registerUrl,
            hasAppKey = false,
            state = WebLoginPopState(),
        )
        assertEquals(WebLoginPopAction.Block, blockedRegister.action)
        assertEquals(WebLoginPopMode.Register, blockedRegister.mode)

        val blockedWithoutMode = decideWebLoginPopAction(
            url = plainUrl,
            hasAppKey = false,
            state = WebLoginPopState(),
        )
        assertEquals(WebLoginPopAction.Block, blockedWithoutMode.action)
        assertEquals(WebLoginPopMode.None, blockedWithoutMode.mode)
    }

    @Test
    fun decideWebLoginPopActionIgnoresDuplicateObservationAndResetsOnLoginPage() {
        val verifyUrl = "https://www.fanbox.cc/pop?mode=verify"
        val first = decideWebLoginPopAction(
            url = verifyUrl,
            hasAppKey = false,
            state = WebLoginPopState(),
        )
        val second = decideWebLoginPopAction(
            url = verifyUrl,
            hasAppKey = false,
            state = first.nextState,
        )

        assertEquals(WebLoginPopAction.Ignore, second.action)
        assertTrue(second.nextState.isPopAllowed)

        val keptOnPop = second.nextState.resetIfLoginPage("https://www.fanbox.cc/pop?mode=verify")
        assertTrue(keptOnPop.hasHandledPop)

        val resetOnLogin = second.nextState.resetIfLoginPage("https://www.fanbox.cc/login")
        assertFalse(resetOnLogin.hasHandledPop)
        assertFalse(resetOnLogin.isPopAllowed)

        val resetOnPixiv = second.nextState.resetIfLoginPage("https://accounts.pixiv.net/login")
        assertFalse(resetOnPixiv.hasHandledPop)
    }
}
