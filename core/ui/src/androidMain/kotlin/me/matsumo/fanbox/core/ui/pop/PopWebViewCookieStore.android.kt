package me.matsumo.fanbox.core.ui.pop

import android.webkit.CookieManager
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.repository.cookie.countSessionIdCookiesInHeader
import me.matsumo.fanbox.core.repository.cookie.countSessionIdCookiesInInfo
import me.matsumo.fanbox.core.repository.cookie.extractCookieNamesFromHeader
import me.matsumo.fanbox.core.repository.cookie.formatAndroidExpireCookieHeaderFromInfo
import me.matsumo.fanbox.core.repository.cookie.formatAndroidExpireCookieHeadersByName
import me.matsumo.fanbox.core.repository.cookie.formatAndroidSetCookieHeader
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import kotlin.coroutines.resume

internal actual suspend fun preparePopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult = withContext(Dispatchers.Main) {
    prepareAndroidPopWebViewCookies(cookies, nowEpochMilliseconds)
}

private suspend fun prepareAndroidPopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult {
    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)

    clearFanboxCookies(cookieManager)

    var seedFailedCount = 0
    for (record in cookies) {
        val header = formatAndroidSetCookieHeader(record, nowEpochMilliseconds)
        val isSaved = setCookieSafely(
            cookieManager = cookieManager,
            header = header,
            cookieName = record.name,
        )
        if (!isSaved) seedFailedCount++
    }

    cookieManager.flush()

    return PopWebViewCookieSeedResult(
        seedFailedCount = seedFailedCount,
        webViewSessionIdCount = countWebViewSessionIdCookies(cookieManager),
    )
}

/**
 * FANBOX ドメインの既存 Cookie だけを `Max-Age=0` で上書きして消す。
 *
 * Android の `CookieManager` にはドメイン指定の削除 API が存在しない。`removeAllCookies` を使うと
 * `accounts.pixiv.net` などの pixiv 側ログイン状態まで消えてしまうため、`www.fanbox.cc` から読める
 * Cookie のみを列挙して `Max-Age=0` で失効させる。
 */
private suspend fun clearFanboxCookies(cookieManager: CookieManager) {
    val expireHeaders = collectFanboxExpireHeaders(cookieManager)

    for (header in expireHeaders) {
        suspendRunCatching {
            setCookieAwait(
                cookieManager = cookieManager,
                url = POP_OBSERVER_ORIGIN,
                header = header,
            )
        }.onFailure { failure ->
            Napier.w(failure) { "Failed to expire existing FANBOX WebView cookie before PoP fallback." }
        }
    }
}

private fun collectFanboxExpireHeaders(cookieManager: CookieManager): List<String> {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
        val infos = CookieManagerCompat.getCookieInfo(cookieManager, POP_OBSERVER_ORIGIN)

        return infos.mapNotNull(::formatAndroidExpireCookieHeaderFromInfo)
    }

    val rawHeader = cookieManager.getCookie(POP_OBSERVER_ORIGIN)

    return extractCookieNamesFromHeader(rawHeader).flatMap(::formatAndroidExpireCookieHeadersByName)
}

private suspend fun setCookieSafely(
    cookieManager: CookieManager,
    header: String,
    cookieName: String,
): Boolean = suspendRunCatching {
    setCookieAwait(
        cookieManager = cookieManager,
        url = POP_OBSERVER_ORIGIN,
        header = header,
    )
}.onFailure { failure ->
    Napier.w(failure) { "Failed to seed Android WebView cookie for PoP fallback: $cookieName" }
}.getOrDefault(false)

private suspend fun setCookieAwait(
    cookieManager: CookieManager,
    url: String,
    header: String,
): Boolean = suspendCancellableCoroutine { continuation ->
    cookieManager.setCookie(url, header) { isSet ->
        if (continuation.isActive) continuation.resume(isSet)
    }
}

private fun countWebViewSessionIdCookies(cookieManager: CookieManager): Int = runCatching {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
        val infos = CookieManagerCompat.getCookieInfo(cookieManager, POP_OBSERVER_ORIGIN)
        countSessionIdCookiesInInfo(infos)
    } else {
        val rawHeader = cookieManager.getCookie(POP_OBSERVER_ORIGIN)
        countSessionIdCookiesInHeader(rawHeader)
    }
}.onFailure { failure ->
    Napier.w(failure) { "Failed to count FANBOXSESSID cookies in Android WebView." }
}.getOrDefault(0)
