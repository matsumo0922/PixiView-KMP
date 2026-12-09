package me.matsumo.fanbox.core.repository.cookie

import me.matsumo.fankt.fanbox.FanboxCookieRecord
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.multiplatform.webview.cookie.Cookie as WebViewCookie

/**
 * WebView の Cookie と fankt の保存形式の相互変換を検証するテスト。
 *
 * `expiresDate` の単位はプラットフォームで揃っておらず、iOS は秒、Android は `Expires` 属性由来なら
 * ミリ秒、`Max-Age` 属性由来なら「現在時刻のミリ秒 + 相対秒」を返す。秒をミリ秒として扱うと必ず過去の
 * 時刻になり、fankt が保存時に落とすためログイン直後にセッションが消える。
 */
class WebViewCookieConverterTest {

    /** 2026-08-02T00:00:00Z 相当。 */
    private val now = 1_785_628_800_000L

    private fun cookie(
        name: String = "FANBOXSESSID",
        value: String = "session-value",
        domain: String? = ".fanbox.cc",
        path: String? = "/",
        expiresDate: Long? = null,
        maxAge: Long? = null,
        isSecure: Boolean? = true,
    ) = WebViewCookie(
        name = name,
        value = value,
        domain = domain,
        path = path,
        expiresDate = expiresDate,
        maxAge = maxAge,
        isSecure = isSecure,
    )

    @Test
    fun millisecondExpiryIsKept() {
        val expiresAtMilliseconds = now + 30L * 24 * 60 * 60 * 1000

        val record = listOf(cookie(expiresDate = expiresAtMilliseconds)).toFanboxCookieRecords(now).single()

        assertEquals(expiresAtMilliseconds, record.expiresAtEpochMilliseconds)
    }

    @Test
    fun secondExpiryIsConvertedToMilliseconds() {
        val expiresAtSeconds = (now + 30L * 24 * 60 * 60 * 1000) / 1000

        val record = listOf(cookie(expiresDate = expiresAtSeconds)).toFanboxCookieRecords(now).single()

        assertEquals(expiresAtSeconds * 1000, record.expiresAtEpochMilliseconds)
    }

    @Test
    fun secondExpiryStaysInTheFuture() {
        val expiresAtSeconds = (now + 30L * 24 * 60 * 60 * 1000) / 1000

        val record = listOf(cookie(expiresDate = expiresAtSeconds)).toFanboxCookieRecords(now).single()

        assertEquals(true, record.expiresAtEpochMilliseconds!! > now)
    }

    @Test
    fun maxAgeIsConvertedToAbsoluteMilliseconds() {
        val record = listOf(cookie(expiresDate = null, maxAge = 3600L)).toFanboxCookieRecords(now).single()

        assertEquals(now + 3_600_000L, record.expiresAtEpochMilliseconds)
    }

    @Test
    fun expiresDateWinsOverMaxAge() {
        val expiresAtMilliseconds = now + 30L * 24 * 60 * 60 * 1000

        val record = listOf(cookie(expiresDate = expiresAtMilliseconds, maxAge = 60L))
            .toFanboxCookieRecords(now)
            .single()

        assertEquals(expiresAtMilliseconds, record.expiresAtEpochMilliseconds)
    }

    @Test
    fun sessionCookieHasNoExpiry() {
        val record = listOf(cookie(expiresDate = null, maxAge = null)).toFanboxCookieRecords(now).single()

        assertNull(record.expiresAtEpochMilliseconds)
    }

    @Test
    fun missingDomainFallsBackToTheSharedFanboxDomain() {
        val record = listOf(cookie(domain = null)).toFanboxCookieRecords(now).single()

        assertEquals(FANBOX_COOKIE_DOMAIN, record.domain)
    }

    @Test
    fun missingPathFallsBackToRoot() {
        val record = listOf(cookie(path = null)).toFanboxCookieRecords(now).single()

        assertEquals("/", record.path)
    }

    @Test
    fun cookiesAreAlwaysStoredAsDomainCookies() {
        val records = listOf(cookie(domain = ".fanbox.cc"), cookie(domain = null))
            .toFanboxCookieRecords(now)

        assertEquals(listOf(false, false), records.map { it.hostOnly })
    }

    @Test
    fun nameValueAndSecureArePreserved() {
        val record = listOf(cookie(name = "n", value = "v", isSecure = true)).toFanboxCookieRecords(now).single()

        assertEquals("n", record.name)
        assertEquals("v", record.value)
        assertEquals(true, record.secure)
    }

    @Test
    fun missingSecureIsTreatedAsInsecure() {
        val record = listOf(cookie(isSecure = null)).toFanboxCookieRecords(now).single()

        assertEquals(false, record.secure)
    }

    @Test
    fun everyCookieIsConverted() {
        val records = listOf(cookie(name = "a"), cookie(name = "b"), cookie(name = "c"))
            .toFanboxCookieRecords(now)

        assertEquals(listOf("a", "b", "c"), records.map { it.name })
    }

    @Test
    fun fanboxRecordConvertsExpiryDomainAndHttpOnlyForWebView() {
        val expiresAtMilliseconds = now + 3_600_000L
        val record = FanboxCookieRecord(
            domain = "fanbox.cc",
            path = "/",
            name = FANBOX_SESSION_COOKIE_NAME,
            value = "session-value",
            expiresAtEpochMilliseconds = expiresAtMilliseconds,
            secure = true,
            hostOnly = false,
        )

        val androidCookie = listOf(record).toWebViewCookies(isIos = false).single()
        val iosCookie = listOf(record).toWebViewCookies(isIos = true).single()

        assertEquals(expiresAtMilliseconds, androidCookie.expiresDate)
        assertEquals("fanbox.cc", androidCookie.domain)
        assertEquals(true, androidCookie.isHttpOnly)

        assertEquals(expiresAtMilliseconds / 1000L, iosCookie.expiresDate)
        assertEquals(".fanbox.cc", iosCookie.domain)
        assertEquals(true, iosCookie.isHttpOnly)
    }

    @Test
    fun normalizeWebViewCookieDomainPrependsDotOnceForIos() {
        assertEquals(".fanbox.cc", normalizeWebViewCookieDomain("fanbox.cc", prependDot = true))
        assertEquals(".fanbox.cc", normalizeWebViewCookieDomain(".fanbox.cc", prependDot = true))
        assertEquals(".fanbox.cc", normalizeWebViewCookieDomain("", prependDot = true))
        assertEquals("fanbox.cc", normalizeWebViewCookieDomain("fanbox.cc", prependDot = false))
    }

    @Test
    fun diffFanboxCookiesMatchesNormalizedIdentityAndSkipsDuplicateSessionId() {
        val before = listOf(
            FanboxCookieRecord(
                domain = "fanbox.cc",
                path = "/",
                name = FANBOX_SESSION_COOKIE_NAME,
                value = "current-session",
                expiresAtEpochMilliseconds = null,
                secure = true,
                hostOnly = false,
            ),
        )
        val after = listOf(
            FanboxCookieRecord(
                domain = ".fanbox.cc",
                path = "/",
                name = FANBOX_SESSION_COOKIE_NAME,
                value = "current-session",
                expiresAtEpochMilliseconds = null,
                secure = true,
                hostOnly = false,
            ),
            FanboxCookieRecord(
                domain = "www.fanbox.cc",
                path = "/",
                name = FANBOX_SESSION_COOKIE_NAME,
                value = "stale-session",
                expiresAtEpochMilliseconds = null,
                secure = true,
                hostOnly = false,
            ),
            FanboxCookieRecord(
                domain = ".fanbox.cc",
                path = "/",
                name = "pop_token",
                value = "new-value",
                expiresAtEpochMilliseconds = null,
                secure = true,
                hostOnly = false,
            ),
        )

        val diff = diffFanboxCookies(before, after)

        assertEquals(listOf("pop_token"), diff.map { it.name })
    }

    @Test
    fun isFanboxCookieDomainMatchesFanboxAndExcludesPixiv() {
        assertEquals(true, isFanboxCookieDomain("fanbox.cc"))
        assertEquals(true, isFanboxCookieDomain(".fanbox.cc"))
        assertEquals(true, isFanboxCookieDomain("www.fanbox.cc"))
        assertEquals(true, isFanboxCookieDomain(".API.FANBOX.CC"))

        assertEquals(false, isFanboxCookieDomain("accounts.pixiv.net"))
        assertEquals(false, isFanboxCookieDomain(".pixiv.net"))
        assertEquals(false, isFanboxCookieDomain("notfanbox.cc"))
        assertEquals(false, isFanboxCookieDomain(""))
        assertEquals(false, isFanboxCookieDomain(null))
    }

    @Test
    fun formatAndroidSetCookieHeaderUsesMaxAgeAndHttpOnlyForSessionCookie() {
        val now = 1_760_000_000_000L
        val sessionRecord = FanboxCookieRecord(
            domain = ".fanbox.cc",
            path = "/",
            name = FANBOX_SESSION_COOKIE_NAME,
            value = "sess-value",
            expiresAtEpochMilliseconds = now + 3_600_000L,
            secure = true,
            hostOnly = false,
        )
        val sessionOnlyRecord = FanboxCookieRecord(
            domain = "",
            path = "",
            name = "other",
            value = "v",
            expiresAtEpochMilliseconds = null,
            secure = false,
            hostOnly = false,
        )
        val expiredRecord = sessionRecord.copy(expiresAtEpochMilliseconds = now - 10_000L)

        assertEquals(
            expected = "FANBOXSESSID=sess-value; Path=/; Domain=.fanbox.cc; Max-Age=3600; Secure; HttpOnly",
            actual = formatAndroidSetCookieHeader(sessionRecord, now),
        )
        assertEquals(
            expected = "other=v; Path=/; Domain=fanbox.cc",
            actual = formatAndroidSetCookieHeader(sessionOnlyRecord, now),
        )
        assertEquals(
            expected = "FANBOXSESSID=sess-value; Path=/; Domain=.fanbox.cc; Max-Age=0; Secure; HttpOnly",
            actual = formatAndroidSetCookieHeader(expiredRecord, now),
        )
    }

    @Test
    fun formatAndroidExpireCookieHeaderFromInfoPreservesScope() {
        assertEquals(
            expected = "FANBOXSESSID=; Path=/; Domain=.fanbox.cc; Max-Age=0",
            actual = formatAndroidExpireCookieHeaderFromInfo(
                "FANBOXSESSID=old; Domain=.fanbox.cc; Path=/; Secure; HttpOnly",
            ),
        )
        assertEquals(
            expected = "FANBOXSESSID=; Path=/pop; Max-Age=0",
            actual = formatAndroidExpireCookieHeaderFromInfo("FANBOXSESSID=old; Path=/pop; Secure"),
        )
        assertEquals(null, formatAndroidExpireCookieHeaderFromInfo("=invalid"))
    }

    @Test
    fun extractCookieNamesAndCountSessionIdCookiesHandlesDuplicates() {
        val rawHeader = "FANBOXSESSID=first; p_ab_id=1; FANBOXSESSID=second"
        val infos = listOf(
            "FANBOXSESSID=first; Domain=.fanbox.cc; Path=/",
            "p_ab_id=1; Domain=.fanbox.cc; Path=/",
            "FANBOXSESSID=second; Path=/",
        )

        assertEquals(listOf("FANBOXSESSID", "p_ab_id"), extractCookieNamesFromHeader(rawHeader))
        assertEquals(2, countSessionIdCookiesInHeader(rawHeader))
        assertEquals(2, countSessionIdCookiesInInfo(infos))
        assertEquals(
            expected = listOf(
                "FANBOXSESSID=; Path=/; Max-Age=0",
                "FANBOXSESSID=; Path=/; Domain=.fanbox.cc; Max-Age=0",
            ),
            actual = formatAndroidExpireCookieHeadersByName("FANBOXSESSID"),
        )
    }
}
