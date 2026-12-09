package me.matsumo.fanbox.core.ui.pop

import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.repository.cookie.FANBOX_SESSION_COOKIE_NAME
import me.matsumo.fanbox.core.repository.cookie.isFanboxCookieDomain
import me.matsumo.fanbox.core.repository.cookie.normalizeWebViewCookieDomain
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import platform.Foundation.NSDate
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPCookieDomain
import platform.Foundation.NSHTTPCookieExpires
import platform.Foundation.NSHTTPCookieName
import platform.Foundation.NSHTTPCookiePath
import platform.Foundation.NSHTTPCookieSecure
import platform.Foundation.NSHTTPCookieValue
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.WebKit.WKHTTPCookieStore
import platform.WebKit.WKWebsiteDataStore
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

internal actual suspend fun preparePopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult = withContext(Dispatchers.Main) {
    prepareIosPopWebViewCookies(cookies)
}

private suspend fun prepareIosPopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
): PopWebViewCookieSeedResult {
    val cookieStore = WKWebsiteDataStore.defaultDataStore().httpCookieStore

    clearFanboxCookies(cookieStore)

    var seedFailedCount = 0
    for (record in cookies) {
        val isSaved = setCookieSafely(cookieStore, record)
        if (!isSaved) seedFailedCount++
    }

    val webViewSessionIdCount = countWebViewSessionIdCookies(cookieStore)

    return PopWebViewCookieSeedResult(
        seedFailedCount = seedFailedCount,
        webViewSessionIdCount = webViewSessionIdCount,
    )
}

private suspend fun clearFanboxCookies(cookieStore: WKHTTPCookieStore) {
    val existing = getAllCookiesAwait(cookieStore)
    val fanboxCookies = existing.filter { cookie -> isFanboxCookieDomain(cookie.domain) }

    for (cookie in fanboxCookies) {
        suspendRunCatching {
            deleteCookieAwait(cookieStore, cookie)
        }.onFailure { failure ->
            Napier.w(failure) { "Failed to delete existing FANBOX iOS WebView cookie before PoP fallback." }
        }
    }
}

private suspend fun setCookieSafely(
    cookieStore: WKHTTPCookieStore,
    record: FanboxCookieRecord,
): Boolean {
    val nsCookie = record.toNsHttpCookie()
    if (nsCookie == null) {
        Napier.w { "Failed to build NSHTTPCookie for PoP fallback: ${record.name}" }

        return false
    }

    return suspendRunCatching {
        setCookieAwait(cookieStore, nsCookie)
        true
    }.onFailure { failure ->
        Napier.w(failure) { "Failed to seed iOS WebView cookie for PoP fallback: ${record.name}" }
    }.getOrDefault(false)
}

private fun FanboxCookieRecord.toNsHttpCookie(): NSHTTPCookie? {
    val normalizedDomain = normalizeWebViewCookieDomain(
        domain = domain,
        prependDot = true,
    )
    val normalizedPath = path.ifBlank { "/" }
    val expiresDate = expiresAtEpochMilliseconds?.let { millis ->
        val seconds = millis.milliseconds.inWholeSeconds.toDouble()
        NSDate.dateWithTimeIntervalSince1970(seconds)
    }

    val properties = buildMap<Any?, Any> {
        put(NSHTTPCookieName, name)
        put(NSHTTPCookieValue, value)
        put(NSHTTPCookieDomain, normalizedDomain)
        put(NSHTTPCookiePath, normalizedPath)
        if (expiresDate != null) put(NSHTTPCookieExpires, expiresDate)
        if (secure) put(NSHTTPCookieSecure, "TRUE")
    }

    return NSHTTPCookie.cookieWithProperties(properties)
}

private suspend fun countWebViewSessionIdCookies(cookieStore: WKHTTPCookieStore): Int = suspendRunCatching {
    getAllCookiesAwait(cookieStore).count { cookie ->
        isFanboxCookieDomain(cookie.domain) && cookie.name == FANBOX_SESSION_COOKIE_NAME
    }
}.onFailure { failure ->
    Napier.w(failure) { "Failed to count FANBOXSESSID cookies in iOS WebView." }
}.getOrDefault(0)

private suspend fun getAllCookiesAwait(cookieStore: WKHTTPCookieStore): List<NSHTTPCookie> = suspendCancellableCoroutine { continuation ->
    cookieStore.getAllCookies { rawCookies ->
        val result = rawCookies.orEmpty().mapNotNull { it as? NSHTTPCookie }
        if (continuation.isActive) continuation.resume(result)
    }
}

private suspend fun deleteCookieAwait(
    cookieStore: WKHTTPCookieStore,
    cookie: NSHTTPCookie,
) = suspendCancellableCoroutine { continuation ->
    cookieStore.deleteCookie(cookie) {
        if (continuation.isActive) continuation.resume(Unit)
    }
}

private suspend fun setCookieAwait(
    cookieStore: WKHTTPCookieStore,
    cookie: NSHTTPCookie,
) = suspendCancellableCoroutine { continuation ->
    cookieStore.setCookie(cookie) {
        if (continuation.isActive) continuation.resume(Unit)
    }
}
