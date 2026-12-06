package me.matsumo.fanbox.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val CODE_VALUE = Regex("^[a-z][a-z0-9_.-]{0,63}$")
private val PATH_SEGMENT = Regex("^[a-z][a-z_.-]{0,31}$")
private val QUERY_NAME = Regex("^[a-z_]{1,32}$")
private val TRUNCATED_ERROR = Regex("^\\s*\\{\\s*\"error\"\\s*:\\s*\"([^\"]*)\"")
private val KNOWN_HOSTS = setOf("www.fanbox.cc", "api.fanbox.cc", "downloads.fanbox.cc", "fanbox.cc", "accounts.pixiv.net", "www.pixiv.net")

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
     * `error` はコードの形をした値だけを残し、`redirectTo` は [scrubUrl] で識別子を伏せる。
     */
    fun describe(): String {
        val code = if (CODE_VALUE.matches(errorCode)) errorCode else "<other:${errorCode.length}>"
        val truncated = if (isTruncated) ", truncated" else ""

        return "error=$code, redirectTo=${redirectTo?.let(::scrubUrl)}$truncated"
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
 * 既知のホスト以外とクリエイターのサブドメインは伏せ、パスは英小文字の語だけを残す。
 * query は名前だけを残し、値は `mode` の英小文字の値だけを残す。fragment は捨てる。
 */
fun scrubUrl(url: String): String {
    val withoutFragment = url.substringBefore('#')
    val scheme = withoutFragment.substringBefore("://", missingDelimiterValue = "")
    val rest = withoutFragment.substringAfter("://")
    val host = rest
        .substringBefore('/')
        .substringBefore('?')
    val path = rest
        .removePrefix(host)
        .substringBefore('?')
    val query = rest.substringAfter('?', missingDelimiterValue = "")

    val shownHost = when {
        host.isEmpty() -> ""
        host in KNOWN_HOSTS -> host
        host.endsWith(".fanbox.cc") -> "<creator>.fanbox.cc"
        else -> "<host>"
    }

    val shownPath = path
        .split('/')
        .joinToString("/") { segment -> if (segment.isEmpty() || PATH_SEGMENT.matches(segment)) segment else "<seg>" }

    val shownQuery = query
        .split('&')
        .filter { it.isNotEmpty() }
        .joinToString("&") { parameter -> scrubQueryParameter(parameter) }

    val prefix = if (scheme.isEmpty()) "" else "$scheme://"
    val suffix = if (shownQuery.isEmpty()) "" else "?$shownQuery"

    return "$prefix$shownHost$shownPath$suffix"
}

private fun scrubQueryParameter(parameter: String): String {
    val name = parameter.substringBefore('=')
    val value = parameter.substringAfter('=', missingDelimiterValue = "")

    if (!QUERY_NAME.matches(name)) return "<name>"

    val isSafeMode = name == "mode" && CODE_VALUE.matches(value)

    return if (isSafeMode) "$name=$value" else name
}
