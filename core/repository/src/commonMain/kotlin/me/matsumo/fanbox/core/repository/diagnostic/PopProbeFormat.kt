package me.matsumo.fanbox.core.repository.diagnostic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.io.encoding.Base64

private const val ECDSA_P256_COMPONENT_SIZE = 32

// 診断結果は利用者が公開の Issue に貼るため、値を出すものを許可リストで決める。
// key は既知の項目名だけを出す。未知の key には動的な識別子が入りうるため伏せる。
private val KNOWN_KEYS = setOf(
    "body", "error", "message", "status", "result", "reason", "type", "mode", "code", "data", "success",
    "redirectTo", "returnTo", "redirectUrl", "url", "challenge", "signature", "publicKey", "kty", "crv", "x", "y",
    "verified", "registered", "expiresIn", "expires_in", "expiresAt", "maxAge", "ttl", "interval", "retryAfter",
    "version", "statusCode", "post", "items", "nextUrl", "id", "title", "user", "count", "plans",
)

// コード値は数字を含まない英小文字の語に限る。数字を含む ID やクリエイター ID を出さないため。
private val CODE_VALUE = Regex("^[a-z]+(?:[_.-][a-z]+)*$")
private val DATETIME_VALUE = Regex("^\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(:\\d{2})?([.,]\\d+)?(Z|[+-]\\d{2}:?\\d{2})?$")
private val CODE_KEYS = setOf("type", "status", "result", "reason", "kty", "crv")

// CODE_KEYS の値として出す既知の値。これ以外は other にまとめる。
private val KNOWN_CODE_VALUES = setOf(
    "ok", "success", "succeeded", "failed", "failure", "error", "pending", "expired", "invalid",
    "verified", "registered", "required", "EC", "P-256", "OKP", "Ed25519",
)

// FANBOX の Web 版が扱う API の error の一覧。これ以外は other にまとめる。
private val KNOWN_ERRORS = setOf(
    "payment_failure",
    "general_error",
    "post_update_failure",
    "follow_failure",
    "force_refresh",
    "pop_key_registration_required",
    "pop_signature_required",
    "discord_api_error",
    "ml_assist_generation_blocked",
)
private val URL_KEYS = setOf("redirectTo", "returnTo", "url", "redirectUrl")
private val NUMBER_KEYS = setOf(
    "status",
    "statusCode",
    "code",
    "expiresIn",
    "expires_in",
    "expiresAt",
    "maxAge",
    "ttl",
    "interval",
    "retryAfter",
    "version",
)
private val PATH_SEGMENTS = setOf(
    "pop", "login", "logout", "auth", "oauth", "authorize", "callback", "verify", "register", "challenge",
    "start", "redirect", "signup", "account", "images", "post", "posts", "files", "w", "creators",
    "supporting", "following", "plans", "home", "notifications", "messages", "settings", "manage",
)
private val QUERY_NAMES = setOf(
    "mode", "return_to", "returnTo", "redirect_to", "redirectTo", "next", "source", "lang", "state", "challenge",
)
private val MODES = setOf("verify", "register")
private val SCHEME = Regex("^([a-z][a-z0-9+.-]*)://", RegexOption.IGNORE_CASE)
private val KNOWN_HOSTS = setOf(
    "www.fanbox.cc",
    "api.fanbox.cc",
    "downloads.fanbox.cc",
    "fanbox.cc",
    "accounts.pixiv.net",
    "oauth.secure.pixiv.net",
    "www.pixiv.net",
)

private val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

/** 末尾の `=` を除いた base64url 文字列に変換する。 */
fun ByteArray.toBase64Url(): String = base64Url.encode(this)

/**
 * DER 形式の ECDSA 署名を、WebCrypto と同じ r‖s の 64 バイトに変換する。
 *
 * DER の INTEGER は先頭に符号のための 0 を付けたり上位の 0 を省いたりするため、r と s をそれぞれ 32 バイトに揃える。
 */
fun derToRawEcdsaSignature(der: ByteArray): ByteArray {
    require(der.size >= 8 && der[0] == 0x30.toByte()) { "Not a DER ECDSA signature" }

    // SEQUENCE の長さは P-256 では 1 バイトに収まるが、長形式（0x81）にも備える。
    var offset = if (der[1] == 0x81.toByte()) 3 else 2

    val rComponent = readDerInteger(der, offset)
    offset = rComponent.second
    val sComponent = readDerInteger(der, offset)

    return rComponent.first.toFixedSize() + sComponent.first.toFixedSize()
}

private fun readDerInteger(der: ByteArray, offset: Int): Pair<ByteArray, Int> {
    require(der[offset] == 0x02.toByte()) { "Expected DER INTEGER at $offset" }

    val length = der[offset + 1].toInt() and 0xFF
    val start = offset + 2

    return der.copyOfRange(start, start + length) to start + length
}

private fun ByteArray.toFixedSize(): ByteArray {
    val trimmed = dropWhile { it == 0.toByte() }.toByteArray()

    require(trimmed.size <= ECDSA_P256_COMPONENT_SIZE) { "ECDSA component too large: ${trimmed.size}" }

    return ByteArray(ECDSA_P256_COMPONENT_SIZE - trimmed.size) + trimmed
}

/**
 * FANBOX の応答を、公開の場に貼っても安全な形に変換する。
 *
 * JSON の object か array なら構造を残し、次のものだけ値を出す。それ以外は種類と長さだけにする。
 * - `error` と `mode` は既知の値か `other`、[CODE_KEYS] の key は [KNOWN_CODE_VALUES] の値か `other`
 * - 日時の形をした文字列
 * - [URL_KEYS] の key の URL（[scrubUrl] で識別子を伏せる）
 * - [NUMBER_KEYS] の key の数値と、真偽値
 *
 * key も [KNOWN_KEYS] にないもの（画像 ID を key にした map など）は伏せる。JSON でない応答は長さだけを返す。
 */
fun redactForDiagnostic(body: String, maxDepth: Int = 4): String {
    // 裸の文字列も JSON の値として読めてしまうため、object と array 以外は本文を出さない。
    val element = runCatching { Json.parseToJsonElement(body) }
        .getOrNull()
        ?.takeIf { it is JsonObject || it is JsonArray } ?: return "<non-json:${body.length}>"

    return redact(element, key = null, depth = 0, maxDepth = maxDepth)
}

private fun redact(
    element: JsonElement,
    key: String?,
    depth: Int,
    maxDepth: Int,
): String = when (element) {
    is JsonNull -> "null"
    is JsonPrimitive -> redactPrimitive(element, key)
    is JsonArray -> redactArray(element, depth, maxDepth)
    is JsonObject -> redactObject(element, depth, maxDepth)
}

private fun redactPrimitive(primitive: JsonPrimitive, key: String?): String {
    val content = primitive.content

    if (!primitive.isString) return redactNonString(content, key)

    return when {
        key == "error" -> "\"${errorCategoryOf(content)}\""
        key == "mode" -> "\"${modeCategoryOf(content)}\""
        key in URL_KEYS -> "\"${scrubUrl(content)}\""
        key in CODE_KEYS -> "\"${if (content in KNOWN_CODE_VALUES) content else "other"}\""
        DATETIME_VALUE.matches(content) -> "\"$content\""
        else -> "<str:${content.length}>"
    }
}

private fun redactNonString(content: String, key: String?): String {
    val isBoolean = content == "true" || content == "false"
    val isSafeNumber = key in NUMBER_KEYS

    return if (isBoolean || isSafeNumber) content else "<num>"
}

private fun redactArray(
    array: JsonArray,
    depth: Int,
    maxDepth: Int,
): String {
    if (array.isEmpty()) return "[]"
    if (depth >= maxDepth) return "[…${array.size}]"

    return "[${redact(array.first(), null, depth + 1, maxDepth)} ×${array.size}]"
}

private fun redactObject(
    obj: JsonObject,
    depth: Int,
    maxDepth: Int,
): String {
    if (depth >= maxDepth) return "{…${obj.size}}"

    return obj.entries.joinToString(prefix = "{", postfix = "}") { (key, value) ->
        val shownKey = if (key in KNOWN_KEYS) key else "<key>"
        "$shownKey:${redact(value, key, depth + 1, maxDepth)}"
    }
}

/**
 * URL から利用者やクリエイター、投稿を特定できる部分を伏せる。
 *
 * 相対 URL も扱う。ホストは既知のものだけを残し、クリエイターのサブドメインとそれ以外は区分にする。
 * パスは [PATH_SEGMENTS] の語だけを残し、query は [QUERY_NAMES] の名前だけを残す。値は `mode` の既知の値だけを残す。
 * 伏せた query の数は `+N` で表す。fragment は捨てる。http と https 以外の scheme の URL は `<unsupported-scheme>` にする。
 */
fun scrubUrl(url: String): String {
    val withoutFragment = url.substringBefore('#')
    val scheme = SCHEME.find(withoutFragment)?.groupValues?.get(1)?.lowercase()

    // Web 版と同じく http と https だけを扱う。それ以外の scheme には任意の文字列が入りうるため、URL ごと伏せる。
    val isUnsupportedScheme = scheme != null && scheme !in setOf("http", "https")
    if (isUnsupportedScheme) return "<unsupported-scheme>"

    val afterScheme = if (scheme == null) withoutFragment else withoutFragment.substring(scheme.length + 3)
    val authority = if (scheme == null) "" else afterScheme.takeWhile { it != '/' && it != '?' }
    val host = authority.lowercase()
    val pathAndQuery = afterScheme.substring(authority.length)
    val path = pathAndQuery.substringBefore('?')
    val query = pathAndQuery.substringAfter('?', missingDelimiterValue = "")

    val shownHost = when {
        scheme == null -> ""
        host in KNOWN_HOSTS -> "$scheme://$host"
        host.endsWith(".fanbox.cc") -> "$scheme://<creator>.fanbox.cc"
        else -> "$scheme://<host>"
    }

    val shownPath = path
        .split('/')
        .joinToString("/") { segment -> if (segment.isEmpty() || segment in PATH_SEGMENTS) segment else "<seg>" }

    return shownHost + shownPath + scrubQuery(query)
}

private fun scrubQuery(query: String): String {
    val parameters = query.split('&').filter { it.isNotEmpty() }
    val known = parameters.filter { it.substringBefore('=') in QUERY_NAMES }
    val hiddenCount = parameters.size - known.size

    val shown = known.map { parameter ->
        val name = parameter.substringBefore('=')
        val value = parameter.substringAfter('=', missingDelimiterValue = "")

        when {
            name != "mode" -> name
            value in MODES -> "mode=$value"
            else -> "mode=other"
        }
    }
    val items = if (hiddenCount > 0) shown + "+$hiddenCount" else shown

    return if (items.isEmpty()) "" else items.joinToString(prefix = "?", separator = "&")
}

/** `error` の値を、FANBOX の Web 版が扱う既知の値か `other` で返す。 */
fun errorCategoryOf(error: String?): String? = error?.let { if (it in KNOWN_ERRORS) it else "other" }

/** `mode` の値を、既知の値か `other` で返す。 */
fun modeCategoryOf(mode: String?): String? = mode?.let { if (it in MODES) it else "other" }

/** URL の query から [name] の値を取り出す。値は伏せずに返すため、結果を診断の出力に含めない。 */
fun queryValueOf(url: String, name: String): String? = url
    .substringBefore('#')
    .substringAfter('?', missingDelimiterValue = "")
    .split('&')
    .firstOrNull { it.substringBefore('=') == name }
    ?.substringAfter('=', missingDelimiterValue = "")
