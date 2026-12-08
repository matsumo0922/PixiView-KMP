package me.matsumo.fanbox.core.model

import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.common_back
import me.matsumo.fanbox.core.resources.creator_fan_card_not_supported
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FANBOX API の失敗分類とエラー状態への変換を検証するテスト。 */
class FanboxErrorKindTest {

    @Test
    fun fanboxErrorKindOfClassifiesKnownStatusCodes() {
        assertEquals(FanboxErrorKind.Unauthorized, fanboxErrorKindOf(401))
        assertEquals(FanboxErrorKind.Forbidden, fanboxErrorKindOf(403))
        assertEquals(FanboxErrorKind.NotFound, fanboxErrorKindOf(404))
        assertEquals(FanboxErrorKind.RateLimited, fanboxErrorKindOf(429))
        assertEquals(FanboxErrorKind.ServerError, fanboxErrorKindOf(500))
        assertEquals(FanboxErrorKind.ServerError, fanboxErrorKindOf(503))
    }

    @Test
    fun fanboxErrorKindOfReturnsNullForUnknownStatusCodeAndMissingStatusCode() {
        assertNull(fanboxErrorKindOf(400))
        assertNull(fanboxErrorKindOf(null))
    }

    @Test
    fun forbiddenKindOfDetectsCloudflareChallenge() {
        val body = "<!DOCTYPE html><html lang=\"en-US\"><head><title>Just a moment...</title>"

        assertEquals(FanboxErrorKind.Challenged, forbiddenKindOf(body))
    }

    @Test
    fun forbiddenKindOfDetectsBlocksByCountryOrRegion() {
        val page = "<p>The owner of this website (www.fanbox.cc) has banned the country or region your IP address is in.</p>"

        assertEquals(FanboxErrorKind.RegionBlocked, forbiddenKindOf("error code: 1009"))
        assertEquals(FanboxErrorKind.RegionBlocked, forbiddenKindOf(page))
    }

    @Test
    fun forbiddenKindOfDetectsOtherCloudflareBlocks() {
        val page = "<title>Attention Required! | Cloudflare</title><h1>Sorry, you have been blocked</h1>"

        assertEquals(FanboxErrorKind.Blocked, forbiddenKindOf("error code: 1020"))
        assertEquals(FanboxErrorKind.Blocked, forbiddenKindOf(page))
    }

    // FANBOX 自身が返す 403（支援していない投稿など）は、これまでどおり権限の不足として扱う。
    @Test
    fun forbiddenKindOfKeepsFanboxRejections() {
        assertEquals(FanboxErrorKind.Forbidden, forbiddenKindOf("{\"error\":\"general_error\"}"))
        assertEquals(FanboxErrorKind.Forbidden, forbiddenKindOf(null))
    }

    @Test
    fun forbiddenKindOfDetectsPopRequiredAndExtractsMode() {
        val signatureBody = """{"error":"pop_signature_required","body":{}}"""
        val registerBody = """{"error":"pop_key_registration_required","body":{}}"""

        assertEquals(FanboxErrorKind.PopRequired, forbiddenKindOf(signatureBody))
        assertEquals(FanboxErrorKind.PopRequired, forbiddenKindOf(registerBody))
        assertEquals(FanboxPopError.SIGNATURE_REQUIRED, popRequiredErrorOf(signatureBody))
        assertEquals(FanboxPopError.KEY_REGISTRATION_REQUIRED, popRequiredErrorOf(registerBody))
        assertNull(popRequiredErrorOf("""{"error":"general_error"}"""))
        assertNull(popRequiredErrorOf("""{"error":true}"""))
        assertNull(popRequiredErrorOf("<html>forbidden</html>"))
    }

    @Test
    fun toFanboxErrorKindReturnsUnknownForNonFanboxException() {
        assertEquals(FanboxErrorKind.Unknown, IllegalStateException().toFanboxErrorKind())
    }

    @Test
    fun toScreenStateErrorKeepsFallbackResourcesForUnknownError() {
        val error = IllegalStateException().toScreenStateError(
            fallbackMessage = Res.string.creator_fan_card_not_supported,
            fallbackRetryTitle = Res.string.common_back,
        )

        assertEquals(Res.string.creator_fan_card_not_supported, error.message)
        assertEquals(Res.string.common_back, error.retryTitle)
    }
}
