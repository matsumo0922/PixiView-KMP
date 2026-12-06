package me.matsumo.fanbox.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** FANBOX の 403 の本文から拒否の理由を取り出す処理を検証するテスト。 */
class FanboxForbiddenDiagnosticTest {

    @Test
    fun forbiddenReasonOfReadsRootErrorAndBodyRedirect() {
        val body = """{"error":"pop_key_registration_required","body":{"redirectTo":"https:\/\/www.fanbox.cc\/pop?mode=verify&token=secret"}}"""

        val reason = forbiddenReasonOf(body)

        assertEquals(
            expected = "error=pop_key_registration_required, redirectTo=https://www.fanbox.cc/pop?mode=verify&+1",
            actual = reason?.describe(),
        )
    }

    // 最上位以外にある同名の項目は、拒否の理由として扱わない。
    @Test
    fun forbiddenReasonOfIgnoresNestedFields() {
        val body = """{"body":{"error":"nested","redirectTo":"https://www.fanbox.cc/x"},"error":"general_error"}"""

        assertEquals(
            expected = FanboxForbiddenReason(
                errorCode = "general_error",
                redirectTo = "https://www.fanbox.cc/x",
                isTruncated = false,
            ),
            actual = forbiddenReasonOf(body),
        )
        assertNull(forbiddenReasonOf("""{"body":{"error":"nested"}}"""))
    }

    @Test
    fun forbiddenReasonOfMarksTruncatedBody() {
        val reason = forbiddenReasonOf("""{"error":"pop_signature_required","body":{"redirectTo":"https://www.fanbox.cc/po…""")

        assertEquals(
            expected = "error=pop_signature_required, redirectTo=null, truncated",
            actual = reason?.describe(),
        )
    }

    @Test
    fun forbiddenReasonOfReturnsNullWithoutError() {
        assertNull(forbiddenReasonOf(null))
        assertNull(forbiddenReasonOf("<html>Forbidden</html>"))
        assertNull(forbiddenReasonOf("""{"body":null}"""))
    }

    // 利用者やクリエイター、投稿を特定できる値を送らない。
    @Test
    fun describeHidesIdentifiers() {
        val body = """{"error":"Post 12345 is hidden","body":{"redirectTo":"https://someone.fanbox.cc/posts/12345?return_to=x#token=secret"}}"""

        val described = forbiddenReasonOf(body)?.describe().orEmpty()

        assertEquals(
            expected = "error=other, redirectTo=https://<creator>.fanbox.cc/<seg>/<seg>?return_to",
            actual = described,
        )
        assertFalse("12345" in described)
        assertFalse("someone" in described)
        assertFalse("secret" in described)
    }

    // 最初の :// より前を scheme とみなさず、相対 URL の query の値を出さない。
    @Test
    fun scrubUrlHandlesRelativeUrl() {
        val scrubbed = scrubUrl("/pop?token=secret&returnTo=https://www.fanbox.cc/")

        assertEquals("/pop?returnTo&+1", scrubbed)
        assertFalse("secret" in scrubbed)
    }

    // 英小文字だけの識別子も、意味を確かめた語でなければ出さない。
    @Test
    fun scrubUrlHidesLowercaseIdentifiers() {
        val scrubbed = scrubUrl("https://www.fanbox.cc/users/alice?mode=alice&alice")

        assertEquals("https://www.fanbox.cc/<seg>/<seg>?mode=other&+1", scrubbed)
        assertFalse("alice" in scrubbed)
        assertEquals("https://www.fanbox.cc/pop?mode=verify", scrubUrl("https://www.fanbox.cc/pop?mode=verify"))
    }

    // http と https 以外の scheme には任意の文字列が入りうるため、URL ごと伏せる。
    @Test
    fun scrubUrlHidesUnsupportedScheme() {
        val scrubbed = scrubUrl("alice-device://www.fanbox.cc/pop")

        assertEquals("<unsupported-scheme>", scrubbed)
        assertFalse("alice" in scrubbed)
    }

    @Test
    fun errorCategoryKeepsOnlyKnownCodes() {
        assertEquals("pop_signature_required", reasonWith("pop_signature_required").errorCategory())
        assertEquals("pop_other", reasonWith("pop_new_code").errorCategory())
        assertEquals("other", reasonWith("user_12345").errorCategory())
    }

    private fun reasonWith(errorCode: String) = FanboxForbiddenReason(
        errorCode = errorCode,
        redirectTo = null,
        isTruncated = false,
    )
}
