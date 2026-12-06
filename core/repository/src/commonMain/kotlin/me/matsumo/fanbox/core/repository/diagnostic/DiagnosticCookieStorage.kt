package me.matsumo.fanbox.core.repository.diagnostic

import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.client.plugins.cookies.fillDefaults
import io.ktor.http.Cookie
import io.ktor.http.Url
import io.ktor.http.parseServerSetCookieHeader
import io.ktor.util.date.GMTDate
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import me.matsumo.fankt.fanbox.FanboxCookieStorage
import kotlin.time.Clock

/**
 * 診断の通信で、アプリの Cookie 保存領域を Ktor の Cookie API として使う。
 *
 * domain・path・hostOnly・期限で送る Cookie を絞り、応答の Set-Cookie を保存領域へ反映する。
 * PoP の後にアプリの通常の通信で同じリクエストをやり直したとき、診断で受け取った Cookie が効くようにするため。
 */
class DiagnosticCookieStorage(private val storage: FanboxCookieStorage) : CookiesStorage {

    override suspend fun get(requestUrl: Url): List<Cookie> {
        val now = Clock.System.now().toEpochMilliseconds()

        return storage
            .snapshot()
            .filter { record -> !record.isExpired(now) && record.matches(requestUrl) }
            .map { record -> record.toCookie() }
    }

    override suspend fun addCookie(requestUrl: Url, cookie: Cookie) {
        val now = Clock.System.now().toEpochMilliseconds()
        val record = cookie.toRecord(requestUrl, now)

        if (record.isExpired(now)) {
            storage.delete(record.domain, record.path, record.name)
        } else {
            storage.upsert(record)
        }
    }

    override fun close(): Unit = Unit

    /** 保存している Cookie の名前を、値を含めずに返す。 */
    suspend fun names(): List<String> = storage
        .snapshot()
        .map { it.name }
        .distinct()
        .sorted()
}

/**
 * Set-Cookie を、値を含めずに属性だけで表す。
 *
 * PoP の確認済みの状態が Cookie で保たれるのか、期限がどれくらいかを判別するために使う。
 */
fun describeSetCookie(header: String): String {
    val cookie = runCatching { parseServerSetCookieHeader(header) }.getOrNull() ?: return "<unparsable:${header.length}>"
    val lifetime = when {
        cookie.maxAge != null -> "maxAge=${cookie.maxAge}"
        cookie.expires != null -> "expires=${cookie.expires?.toHttpDateOrNull()}"
        else -> "session"
    }
    val isDeletion = cookie.value.isEmpty() || cookie.maxAge == 0

    return buildString {
        append(cookie.name)
        append("(")
        append(if (isDeletion) "delete" else "set")
        append(", $lifetime")
        append(", domain=${cookie.domain ?: "host-only"}")
        append(", path=${cookie.path ?: "-"}")
        if (cookie.secure) append(", secure")
        if (cookie.httpOnly) append(", httpOnly")
        cookie.extensions["SameSite"]?.let { append(", sameSite=$it") }
        append(")")
    }
}

private fun GMTDate.toHttpDateOrNull(): String = "$year-${(month.ordinal + 1).toString().padStart(2, '0')}-${dayOfMonth.toString().padStart(2, '0')}"

private fun FanboxCookieRecord.isExpired(now: Long): Boolean = expiresAtEpochMilliseconds?.let { it <= now } == true

private fun FanboxCookieRecord.matches(requestUrl: Url): Boolean {
    val requestHost = requestUrl.host.lowercase()
    val cookieDomain = domain.trimStart('.').lowercase()
    val domainMatches = if (hostOnly) requestHost == cookieDomain else requestHost == cookieDomain || requestHost.endsWith(".$cookieDomain")

    if (!domainMatches) return false
    if (secure && requestUrl.protocol.name != "https") return false

    val requestPath = requestUrl.encodedPath.ifBlank { "/" }
    val cookiePath = path.ifBlank { "/" }
    val hasPathBoundary = cookiePath.endsWith('/') || requestPath.getOrNull(cookiePath.length) == '/'

    return requestPath == cookiePath || (requestPath.startsWith(cookiePath) && hasPathBoundary)
}

private fun FanboxCookieRecord.toCookie(): Cookie = Cookie(
    name = name,
    value = value,
    expires = expiresAtEpochMilliseconds?.let(::GMTDate),
    domain = domain,
    path = path,
    secure = secure,
)

private fun Cookie.toRecord(requestUrl: Url, now: Long): FanboxCookieRecord {
    val normalized = fillDefaults(requestUrl)
    val expiresAt = normalized.maxAge?.let { now + it * 1_000L } ?: normalized.expires?.timestamp

    return FanboxCookieRecord(
        domain = normalized.domain
            .orEmpty()
            .trimStart('.')
            .lowercase()
            .ifBlank { requestUrl.host.lowercase() },
        path = normalized.path?.takeIf { it.startsWith('/') } ?: "/",
        name = normalized.name,
        value = normalized.value,
        expiresAtEpochMilliseconds = expiresAt,
        secure = normalized.secure,
        hostOnly = domain.isNullOrBlank(),
    )
}
