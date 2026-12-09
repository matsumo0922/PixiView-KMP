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
import me.matsumo.fanbox.core.repository.cookie.formatAndroidSetCookieHeader
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import kotlin.coroutines.resume

private const val POP_FALLBACK_COOKIE_URL = "https://www.fanbox.cc/pop"

internal actual suspend fun preparePopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult = suspendRunCatching {
    prepareAndroidPopWebViewCookies(cookies, nowEpochMilliseconds)
}.onFailure { failure ->
    Napier.w(failure) { "Failed to prepare Android WebView cookies for PoP fallback." }
}.getOrDefault(
    PopWebViewCookieSeedResult(
        seedFailedCount = cookies.size,
        webViewSessionIdCount = 0,
    ),
)

private suspend fun prepareAndroidPopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult {
    val cookieManager = withContext(Dispatchers.Main) {
        CookieManager.getInstance().also { it.setAcceptCookie(true) }
    }

    val seedFailedCount = withContext(Dispatchers.Main) {
        seedAndroidCookies(
            cookieManager = cookieManager,
            cookies = cookies,
            nowEpochMilliseconds = nowEpochMilliseconds,
        )
    }

    // flush() は同期のディスク I/O を伴うため、メインスレッドを塞がないよう IO ディスパッチャで実行する。
    withContext(Dispatchers.IO) {
        cookieManager.flush()
    }

    val webViewSessionIdCount = withContext(Dispatchers.Main) {
        countWebViewSessionIdCookies(cookieManager)
    }

    return PopWebViewCookieSeedResult(
        seedFailedCount = seedFailedCount,
        webViewSessionIdCount = webViewSessionIdCount,
    )
}

private suspend fun seedAndroidCookies(
    cookieManager: CookieManager,
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): Int {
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

    return seedFailedCount
}

private suspend fun setCookieSafely(
    cookieManager: CookieManager,
    header: String,
    cookieName: String,
): Boolean = suspendRunCatching {
    setCookieAwait(
        cookieManager = cookieManager,
        url = POP_FALLBACK_COOKIE_URL,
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
        val infos = CookieManagerCompat.getCookieInfo(cookieManager, POP_FALLBACK_COOKIE_URL)
        countSessionIdCookiesInInfo(infos)
    } else {
        val rawHeader = cookieManager.getCookie(POP_FALLBACK_COOKIE_URL)
        countSessionIdCookiesInHeader(rawHeader)
    }
}.onFailure { failure ->
    Napier.w(failure) { "Failed to count FANBOXSESSID cookies in Android WebView." }
}.getOrDefault(0)
