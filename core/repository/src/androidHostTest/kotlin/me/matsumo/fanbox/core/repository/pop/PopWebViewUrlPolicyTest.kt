package me.matsumo.fanbox.core.repository.pop

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ログイン WebView の PoP 遷移判定と記録用サニタイズを検証するテスト。 */
class PopWebViewUrlPolicyTest {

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
