package me.matsumo.fanbox.core.common.util

import kotlin.test.Test
import kotlin.test.assertEquals

/** 診断の種類だけを残し、通信内容を送信しないことを検証する。 */
class CrashReportMessageTest {
    @Test
    fun omitsUnknownMessagesAndMissingMessages() {
        assertEquals(
            expected = "",
            actual = crashReportMessage(null),
        )
        assertEquals(
            expected = "",
            actual = crashReportMessage("opaque-secret"),
        )
        assertEquals(
            expected = "",
            actual = crashReportMessage("GET https://example.org/private?token=secret"),
        )
    }

    @Test
    fun discardsCredentialsEvenAfterKnownPrefixes() {
        val message = "FANBOX PoP. Cookie: FANBOXSESSID=secret\nAuthorization: Bearer token"

        assertEquals(
            expected = "FANBOX PoP",
            actual = crashReportMessage(message),
        )
    }

    @Test
    fun discardsRedirectUrl() {
        val message = "FANBOX forbidden. redirectTo=https://example.org/private?token=secret"

        assertEquals(
            expected = "FANBOX forbidden",
            actual = crashReportMessage(message),
        )
    }
}
