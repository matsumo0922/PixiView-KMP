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
            expected = "error=pop_key_registration_required, redirectTo=https://www.fanbox.cc/pop?mode=verify&token",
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
            expected = "error=<other:20>, redirectTo=https://<creator>.fanbox.cc/posts/<seg>?return_to",
            actual = described,
        )
        assertFalse("12345" in described)
        assertFalse("someone" in described)
        assertFalse("secret" in described)
    }
}
