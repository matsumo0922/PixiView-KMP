package me.matsumo.fanbox.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val TRUNCATED_ERROR = Regex("^\\s*\\{\\s*\"error\"\\s*:\\s*\"([^\"]*)\"")
private val SCHEME = Regex("^([a-z][a-z0-9+.-]*)://", RegexOption.IGNORE_CASE)

// クラッシュレポート基盤へ送る値は、意味を確かめたものだけにする。それ以外は区分にまとめる。
private val KNOWN_ERRORS = setOf("pop_key_registration_required", "pop_signature_required", "general_error")
private val KNOWN_HOSTS = setOf("www.fanbox.cc", "api.fanbox.cc", "downloads.fanbox.cc", "fanbox.cc", "accounts.pixiv.net")
private val KNOWN_PATH_SEGMENTS = setOf("pop", "login", "logout", "auth", "verify", "register", "challenge")
private val KNOWN_QUERY_NAMES = setOf("mode", "return_to", "returnTo", "redirect_to", "redirectTo")
private val KNOWN_MODES = setOf("verify", "register")

/**
 * FANBOX 自身が返した HTTP 403 の理由。
 *
 * [isTruncated] は本文が途中で切れていて JSON として読めず、先頭の `error` だけを拾ったことを表す。
 */
data class FanboxForbiddenReason(
    val errorCode: String,
    val redirectTo: String?,
    val isTruncated: Boolean,
) {
    /**
     * クラッシュレポート基盤へ送れる形で理由を表す。
     *
     * `error` は [errorCategory] で区分にし、`redirectTo` は [scrubUrl] で識別子を伏せる。
     */
    fun describe(): String {
        val truncated = if (isTruncated) ", truncated" else ""

        return "error=${errorCategory()}, redirectTo=${redirectTo?.let(::scrubUrl)}$truncated"
    }

    /** `error` を、意味を確かめたコードか `pop_other` / `other` の区分で返す。 */
    fun errorCategory(): String = when {
        errorCode in KNOWN_ERRORS -> errorCode
        errorCode.startsWith("pop_") -> "pop_other"
        else -> "other"
    }
}

/**
 * HTTP 403 の本文から、FANBOX が返した拒否の理由を取り出す。
 *
 * 本文の最上位の `error` と `body.redirectTo` を読む。`error` を持たない本文には null を返す。
 * 本文は fankt が 2,048 文字で切るため、JSON として読めない場合は先頭の `error` だけを拾う。
 */
fun forbiddenReasonOf(rawBody: String?): FanboxForbiddenReason? {
    if (rawBody.isNullOrBlank()) return null

    val root = runCatching { Json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull()

    if (root == null) {
        val errorCode = TRUNCATED_ERROR.find(rawBody)?.groupValues?.get(1) ?: return null
        return FanboxForbiddenReason(errorCode = errorCode, redirectTo = null, isTruncated = true)
    }

    val errorCode = (root["error"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    val redirectTo = ((root["body"] as? JsonObject)?.get("redirectTo") as? JsonPrimitive)?.takeIf { it.isString }?.content

    return FanboxForbiddenReason(errorCode = errorCode, redirectTo = redirectTo, isTruncated = false)
}

/**
 * URL から利用者やクリエイター、投稿を特定できる部分を伏せる。
 *
 * 相対 URL も扱う。ホストは既知のものだけを残し、クリエイターのサブドメインとそれ以外は区分にする。
 * パスは意味を確かめた語だけを残し、query は既知の名前だけを残す。値は `mode` の既知の値だけを残す。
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
        .joinToString("/") { segment -> if (segment.isEmpty() || segment in KNOWN_PATH_SEGMENTS) segment else "<seg>" }

    return shownHost + shownPath + scrubQuery(query)
}

private fun scrubQuery(query: String): String {
    val parameters = query.split('&').filter { it.isNotEmpty() }
    val known = parameters.filter { it.substringBefore('=') in KNOWN_QUERY_NAMES }
    val hiddenCount = parameters.size - known.size

    val shown = known.map { parameter ->
        val name = parameter.substringBefore('=')
        val value = parameter.substringAfter('=', missingDelimiterValue = "")

        when {
            name != "mode" -> name
            value in KNOWN_MODES -> "mode=$value"
            else -> "mode=other"
        }
    }
    val items = if (hiddenCount > 0) shown + "+$hiddenCount" else shown

    return if (items.isEmpty()) "" else items.joinToString(prefix = "?", separator = "&")
}
