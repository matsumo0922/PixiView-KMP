package me.matsumo.fanbox.core.repository.cookie

import me.matsumo.fankt.fanbox.FanboxCookieRecord
import kotlin.time.Duration.Companion.milliseconds
import com.multiplatform.webview.cookie.Cookie as WebViewCookie

/**
 * WebView の Cookie を fankt の保存形式へ変換する。
 *
 * [nowEpochMilliseconds] は `maxAge` を絶対時刻へ直すための基準時刻である。
 *
 * WebView 側の `domain` と `path` は、Android で `GET_COOKIE_INFO` に対応していない端末では null に
 * なる。その場合は [FANBOX_COOKIE_DOMAIN] を補う。Cookie を取得しているのは `www.fanbox.cc` だが
 * API は `api.fanbox.cc` へ送るため、取得元ホストで補うと FANBOXSESSID がリクエストに載らなくなる。
 *
 * `hostOnly` は常に false とする。FANBOX の認証 Cookie はサブドメインをまたいで使う必要があり、
 * fankt の Room storage も schema v3 で全レコードをドメイン Cookie として保存するため、ここで true を
 * 立てても永続化を経た時点で false に戻る。
 */
fun List<WebViewCookie>.toFanboxCookieRecords(nowEpochMilliseconds: Long): List<FanboxCookieRecord> = map { cookie ->
    FanboxCookieRecord(
        domain = cookie.domain ?: FANBOX_COOKIE_DOMAIN,
        path = cookie.path ?: "/",
        name = cookie.name,
        value = cookie.value,
        expiresAtEpochMilliseconds = cookie.expiresAtEpochMilliseconds(nowEpochMilliseconds),
        secure = cookie.isSecure ?: false,
        hostOnly = false,
    )
}

/**
 * fankt の保存形式の Cookie を WebView へ渡す形式へ変換する。
 *
 * `compose-webview-multiplatform` の `setCookie` は iOS が秒、Android がミリ秒を期待する。
 * また iOS の `NSHTTPCookie` は先頭に `.` の無い domain を host-only として扱うため、
 * [isIos] が true のときはサブドメインへ届くよう先頭に `.` を補う。
 * `FANBOXSESSID` には `HttpOnly` を維持する。
 */
fun List<FanboxCookieRecord>.toWebViewCookies(isIos: Boolean): List<WebViewCookie> = map { record ->
    WebViewCookie(
        name = record.name,
        value = record.value,
        domain = normalizeWebViewCookieDomain(record.domain, prependDot = isIos),
        path = record.path.ifBlank { "/" },
        expiresDate = record.expiresAtEpochMilliseconds?.let { millis ->
            if (isIos) millis / MILLISECONDS_PER_SECOND else millis
        },
        isSessionOnly = record.expiresAtEpochMilliseconds == null,
        isSecure = record.secure,
        isHttpOnly = if (record.name == FANBOX_SESSION_COOKIE_NAME) true else null,
    )
}

/**
 * WebView へ渡す Cookie の domain を正規化する。
 *
 * 空文字なら [FANBOX_COOKIE_DOMAIN] を使い、[prependDot] が true の場合は先頭に `.` を付ける（二重にはしない）。
 */
fun normalizeWebViewCookieDomain(domain: String, prependDot: Boolean): String {
    val base = domain.ifBlank { FANBOX_COOKIE_DOMAIN }

    return if (prependDot && !base.startsWith(".")) ".$base" else base
}

/**
 * Cookie の domain が FANBOX（`fanbox.cc` またはそのサブドメイン）に属するかを判定する。
 */
fun isFanboxCookieDomain(domain: String?): Boolean {
    if (domain.isNullOrBlank()) return false

    val normalized = domain
        .trim()
        .trimStart('.')
        .lowercase()

    return normalized == FANBOX_COOKIE_DOMAIN || normalized.endsWith(".$FANBOX_COOKIE_DOMAIN")
}

/**
 * Android の `CookieManager.setCookie` へ渡す `Set-Cookie` 文字列を組み立てる。
 *
 * ライブラリの `Expires` 書式（12 時間制 `hh`）による期限ずれを避けるため、`Expires` ではなく
 * [nowEpochMilliseconds] からの相対秒を `Max-Age` として出力する。
 * `FANBOXSESSID` には `HttpOnly` を維持する。
 */
fun formatAndroidSetCookieHeader(
    record: FanboxCookieRecord,
    nowEpochMilliseconds: Long,
): String {
    val domain = normalizeWebViewCookieDomain(record.domain, prependDot = false)
    val path = record.path.ifBlank { "/" }
    val maxAgeSeconds = record.expiresAtEpochMilliseconds?.let { expiresAt ->
        (expiresAt - nowEpochMilliseconds)
            .milliseconds
            .inWholeSeconds
            .coerceAtLeast(0L)
    }

    return buildList {
        add("${record.name}=${record.value}")
        add("Path=$path")
        add("Domain=$domain")
        if (maxAgeSeconds != null) add("Max-Age=$maxAgeSeconds")
        if (record.secure) add("Secure")
        if (record.name == FANBOX_SESSION_COOKIE_NAME) add("HttpOnly")
    }.joinToString(separator = "; ")
}

/**
 * Android の `CookieManagerCompat.getCookieInfo` の 1 エントリから、同じスコープの Cookie を
 * `Max-Age=0` で失効させる `Set-Cookie` 文字列を組み立てる。
 *
 * `Domain` 属性を含まないエントリは host-only Cookie として扱い、`Domain` を付けずに出力する。
 */
fun formatAndroidExpireCookieHeaderFromInfo(cookieInfo: String): String? {
    val segments = cookieInfo
        .split(';')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    val name = segments
        .firstOrNull()
        ?.substringBefore('=', missingDelimiterValue = "")
        ?.trim()
    if (name.isNullOrEmpty()) return null

    var domain: String? = null
    var path = "/"

    for (segment in segments.drop(1)) {
        val key = segment.substringBefore('=', missingDelimiterValue = segment).trim()
        val value = segment.substringAfter('=', missingDelimiterValue = "").trim()
        when {
            key.equals("Domain", ignoreCase = true) && value.isNotEmpty() -> domain = value
            key.equals("Path", ignoreCase = true) && value.isNotEmpty() -> path = value
        }
    }

    return buildList {
        add("$name=")
        add("Path=$path")
        if (domain != null) add("Domain=$domain")
        add("Max-Age=0")
    }.joinToString(separator = "; ")
}

/**
 * Android の `CookieManager.getCookie` が返す `name=value; ...` 文字列から Cookie 名を重複なく取り出す。
 */
fun extractCookieNamesFromHeader(rawCookieHeader: String?): List<String> {
    if (rawCookieHeader.isNullOrBlank()) return emptyList()

    return rawCookieHeader
        .split(';')
        .mapNotNull { entry ->
            entry
                .substringBefore('=', missingDelimiterValue = "")
                .trim()
                .ifEmpty { null }
        }
        .distinct()
}

/**
 * `GET_COOKIE_INFO` 非対応端末向けに、指定した Cookie 名を host-only とドメイン Cookie（`.fanbox.cc`）の
 * 両方で失効させる `Set-Cookie` 文字列を返す。
 */
fun formatAndroidExpireCookieHeadersByName(name: String): List<String> {
    if (name.isBlank()) return emptyList()

    return listOf(
        "$name=; Path=/; Max-Age=0",
        "$name=; Path=/; Domain=.$FANBOX_COOKIE_DOMAIN; Max-Age=0",
    )
}

/**
 * `CookieManagerCompat.getCookieInfo` の各エントリから `FANBOXSESSID` の件数を数える。
 */
fun countSessionIdCookiesInInfo(cookieInfos: List<String>): Int = cookieInfos.count { info ->
    val name = info
        .substringBefore(';')
        .substringBefore('=', missingDelimiterValue = "")
        .trim()
    name == FANBOX_SESSION_COOKIE_NAME
}

/**
 * `CookieManager.getCookie` の戻り値文字列から `FANBOXSESSID` の件数を数える。
 */
fun countSessionIdCookiesInHeader(rawCookieHeader: String?): Int {
    if (rawCookieHeader.isNullOrBlank()) return 0

    return rawCookieHeader
        .split(';')
        .count { entry -> entry.substringBefore('=', missingDelimiterValue = "").trim() == FANBOX_SESSION_COOKIE_NAME }
}

/**
 * 変更前後の Cookie 一覧を `(正規化した domain, path, name)` で比較し、値が変わったか新規の Cookie だけを返す。
 *
 * [after] に `FANBOXSESSID` が複数含まれる場合はどの値が正か判定できないため、`FANBOXSESSID` を書き戻し対象から除く。
 */
fun diffFanboxCookies(
    before: List<FanboxCookieRecord>,
    after: List<FanboxCookieRecord>,
): List<FanboxCookieRecord> {
    val hasDuplicateSessionId = after.count { record -> record.name == FANBOX_SESSION_COOKIE_NAME } > 1
    val beforeValues = before.associate { record -> record.identityKey() to record.value }

    return after.filter { record ->
        val isAmbiguousSessionId = hasDuplicateSessionId && record.name == FANBOX_SESSION_COOKIE_NAME
        !isAmbiguousSessionId && beforeValues[record.identityKey()] != record.value
    }
}

private fun FanboxCookieRecord.identityKey(): Triple<String, String, String> = Triple(
    first = domain.trimStart('.').lowercase(),
    second = path.ifBlank { "/" },
    third = name,
)

/**
 * Cookie の有効期限を、fankt が要求する絶対時刻のミリ秒として返す。
 *
 * WebView 側の `expiresDate` はプラットフォームで単位が揃っていない。iOS は `timeIntervalSince1970`
 * の秒をそのまま入れ、Android は `Expires` 属性由来ならミリ秒、`Max-Age` 属性由来なら現在時刻に相対秒
 * をそのまま足した値を入れる。秒とミリ秒では 3 桁違い、秒として解釈すべき値をミリ秒とみなすと必ず
 * 過去の時刻になる。fankt 0.1.0 は期限切れの Cookie を保存時に落とすため、そのまま渡すとログイン
 * 直後にセッションが消える。
 *
 * 値の大きさで単位を判定する。[SECONDS_MILLISECONDS_BOUNDARY] 未満ならミリ秒としては 2001 年より前を
 * 指すことになり、Cookie の有効期限としては現れない。その場合は秒とみなして 1000 倍する。
 *
 * `expiresDate` が無く `maxAge` だけがある場合は、[nowEpochMilliseconds] に相対秒を加えて絶対値に
 * する。どちらも無い Cookie はセッション Cookie であり、期限なしとして扱う。
 */
private fun WebViewCookie.expiresAtEpochMilliseconds(nowEpochMilliseconds: Long): Long? {
    val rawExpiresDate = expiresDate
        ?: return maxAge?.let { nowEpochMilliseconds + it * MILLISECONDS_PER_SECOND }

    return if (rawExpiresDate < SECONDS_MILLISECONDS_BOUNDARY) {
        rawExpiresDate * MILLISECONDS_PER_SECOND
    } else {
        rawExpiresDate
    }
}

/** Cookie の domain 属性が取れない場合に補うドメイン。サブドメインにも送られる。 */
const val FANBOX_COOKIE_DOMAIN: String = "fanbox.cc"

/** FANBOX のセッション Cookie 名。 */
const val FANBOX_SESSION_COOKIE_NAME: String = "FANBOXSESSID"

/** FANBOX 向けの WebView（ログインと PoP の予備手続き）で共通して使う User-Agent。 */
const val FANBOX_WEBVIEW_USER_AGENT: String =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

private const val MILLISECONDS_PER_SECOND: Long = 1000L

/** 2001-09-09T01:46:40Z。これ未満の値はミリ秒ではなく秒とみなす。 */
private const val SECONDS_MILLISECONDS_BOUNDARY: Long = 1_000_000_000_000L
