package me.matsumo.fanbox.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** FANBOX の 403 の本文から拒否の理由を取り出す処理を検証するテスト。 */
class FanboxForbiddenDiagnosticTest {

    @Test
    fun forbiddenDiagnosticOfExtractsErrorCodeAndRedirectWithoutQueryValues() {
        val body = """{"error":"pop_key_registration_required","body":{"redirectTo":"https:\/\/www.fanbox.cc\/pop?mode=verify&token=secret"}}"""

        assertEquals(
            expected = "error=pop_key_registration_required, redirectTo=https://www.fanbox.cc/pop?mode&token",
            actual = forbiddenDiagnosticOf(body),
        )
    }

    @Test
    fun forbiddenDiagnosticOfKeepsRedirectWithoutQuery() {
        val body = """{"error":"pop_signature_required","body":{"redirectTo":"https://www.fanbox.cc/pop"}}"""

        assertEquals("error=pop_signature_required, redirectTo=https://www.fanbox.cc/pop", forbiddenDiagnosticOf(body))
    }

    @Test
    fun forbiddenDiagnosticOfReturnsNullsForBodyWithoutKnownFields() {
        assertEquals("error=general_error, redirectTo=null", forbiddenDiagnosticOf("""{"error":"general_error"}"""))
        assertEquals("error=null, redirectTo=null", forbiddenDiagnosticOf("<html>Forbidden</html>"))
        assertEquals("error=null, redirectTo=null", forbiddenDiagnosticOf(null))
    }
}
