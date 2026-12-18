package me.matsumo.fanbox.core.common.util

import kotlin.test.Test
import kotlin.test.assertEquals

/** 本文の送信可否は診断の文言に依存しないことを検証する。 */
class CrashReportMessageTest {
    @Test
    fun preservesDiagnosticDetails() {
        val message = "Guest parseResponse failed for post.info (GuestFailure)"

        assertEquals(
            expected = message,
            actual = crashReportMessage(
                exception = IllegalStateException(message),
                isDiagnostic = true,
            ),
        )
    }

    @Test
    fun omitsUntrustedMessagesEvenWithADiagnosticPrefix() {
        val message = "FANBOX PoP. Cookie: FANBOXSESSID=secret\nGET https://example.org/?token=secret"

        assertEquals(
            expected = "",
            actual = crashReportMessage(
                exception = IllegalStateException(message),
                isDiagnostic = false,
            ),
        )
    }

    @Test
    fun omitsMissingDiagnosticMessage() {
        assertEquals(
            expected = "",
            actual = crashReportMessage(
                exception = IllegalStateException(),
                isDiagnostic = true,
            ),
        )
    }
}
