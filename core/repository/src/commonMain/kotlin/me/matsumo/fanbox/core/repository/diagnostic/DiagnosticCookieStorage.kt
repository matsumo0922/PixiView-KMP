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
        // 応答元が設定できない Domain の Cookie は、既存の Cookie に作用させない。
        if (!isAcceptable(requestUrl, cookie)) return

        val now = Clock.System.now().toEpochMilliseconds()
        val record = cookie.toRecord(requestUrl, now)

        if (record.isExpired(now)) {
            storage.delete(record.domain, record.path, record.name)
        } else {
            storage.upsert(record)
        }
    }

    override fun close(): Unit = Unit

    /** 保存している Cookie の名前を、値を含めずに返す。未知の名前は件数だけにする。 */
    suspend fun names(): List<String> {
        val names = storage
            .snapshot()
            .map { it.name }
            .distinct()
        val shown = names.map(::cookieNameCategoryOf).sorted()
        val known = shown.filter { it != "other" }
        val otherCount = shown.size - known.size

        return if (otherCount > 0) known + "other×$otherCount" else known
    }
}

private val KNOWN_COOKIE_NAMES = setOf(
    "FANBOXSESSID",
    "__cf_bm",
    "cf_clearance",
    "privacy_policy_agreement",
    "privacy_policy_notification",
    "p_ab_id",
    "p_ab_id_2",
    "p_ab_d_id",
)
private val POP_COOKIE_NAME = Regex("^[A-Za-z_]*[Pp][Oo][Pp][A-Za-z_]*$")
private val SAME_SITE_VALUES = setOf("Lax", "Strict", "None")

/**
 * Cookie の名前を、診断の出力に出せる形で返す。
 *
 * 既知の名前はそのまま、PoP に関わりそうな名前は `pop-candidate`、それ以外は `other` にする。
 * PoP の確認済みの状態を保つ Cookie があるかを、名前を出さずに判別するため。
 */
fun cookieNameCategoryOf(name: String): String = when {
    name in KNOWN_COOKIE_NAMES -> name
    POP_COOKIE_NAME.matches(name) -> "pop-candidate"
    else -> "other"
}

/**
 * 応答元のホストが [cookie] を設定できるかを返す。
 *
 * FANBOX のホストからの Cookie だけを受け付け、Domain 属性は応答元のホストを含む FANBOX のドメインに限る。
 */
fun isAcceptable(requestUrl: Url, cookie: Cookie): Boolean {
    val host = requestUrl.host.lowercase()
    val isFanboxHost = host == "fanbox.cc" || host.endsWith(".fanbox.cc")

    if (!isFanboxHost) return false

    val domain = cookie.domain?.trimStart('.')?.lowercase() ?: return true
    val isFanboxDomain = domain == "fanbox.cc" || domain.endsWith(".fanbox.cc")

    return isFanboxDomain && (host == domain || host.endsWith(".$domain"))
}

/**
 * Set-Cookie を、値を含めずに属性だけで表す。
 *
 * PoP の確認済みの状態が Cookie で保たれるのか、期限がどれくらいかを判別するために使う。
 * Domain と Path は区分だけにし、期限は [nowEpochMilliseconds] からの秒数で表す。
 */
fun describeSetCookie(header: String, nowEpochMilliseconds: Long): String {
    val cookie = runCatching { parseServerSetCookieHeader(header) }.getOrNull() ?: return "<unparsable>"
    val expiresAt = cookie.expires?.timestamp
    val isExpired = expiresAt != null && expiresAt <= nowEpochMilliseconds
    val isDeletion = cookie.value.isEmpty() || cookie.maxAge == 0 || isExpired
    val name = cookieNameCategoryOf(cookie.name)
    val path = if (cookie.path.isNullOrEmpty() || cookie.path == "/") "path=root" else "path=limited"
    val flags = listOfNotNull(
        "secure".takeIf { cookie.secure },
        "httpOnly".takeIf { cookie.httpOnly },
        cookie.extensions["SameSite"]?.let { "sameSite=${if (it in SAME_SITE_VALUES) it else "other"}" },
    )
    val attributes = listOf(
        if (isDeletion) "delete" else "set",
        lifetimeOf(cookie.maxAge, expiresAt, nowEpochMilliseconds),
        domainCategoryOf(cookie.domain),
        path,
    ) + flags

    return "$name(${attributes.joinToString(", ")})"
}

private fun lifetimeOf(
    maxAge: Int?,
    expiresAt: Long?,
    nowEpochMilliseconds: Long,
): String = when {
    maxAge != null -> "maxAge=${maxAge}s"
    expiresAt != null -> "expiresIn=${(expiresAt - nowEpochMilliseconds) / 1_000}s"
    else -> "session"
}

private fun domainCategoryOf(domain: String?): String {
    val value = domain?.trimStart('.')?.lowercase() ?: return "host-only"

    return when {
        value == "fanbox.cc" -> "domain=fanbox.cc"
        value.endsWith(".fanbox.cc") -> "domain=subdomain"
        else -> "domain=other"
    }
}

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
