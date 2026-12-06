package me.matsumo.fanbox.core.repository.diagnostic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.io.encoding.Base64

private const val ECDSA_P256_COMPONENT_SIZE = 32

// 診断結果は利用者が公開の Issue に貼るため、値をそのまま残す key を限る。
private val VISIBLE_KEYS = setOf("error", "mode", "status", "result", "message", "type")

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
 * JSON なら構造と key を残し、[VISIBLE_KEYS] 以外の文字列は長さだけに置き換える。
 * `redirectTo` は query の値を捨てた URL にする。配列は要素数と先頭の要素の形だけを残す。
 * JSON でない応答は長さだけを返す。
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
    if (!primitive.isString) return primitive.content

    return when (key) {
        "redirectTo", "returnTo" -> "\"${withoutQueryValues(primitive.content)}\""
        in VISIBLE_KEYS -> "\"${primitive.content}\""
        else -> "<string:${primitive.content.length}>"
    }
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
        "$key:${redact(value, key, depth + 1, maxDepth)}"
    }
}

/** URL の query の値を捨て、名前だけを残す。`mode` だけは手順の判別に要るため値を残す。 */
fun withoutQueryValues(url: String): String {
    val base = url.substringBefore('?')
    val query = url.substringAfter('?', missingDelimiterValue = "")

    if (query.isEmpty()) return base

    val names = query
        .split('&')
        .joinToString("&") { parameter ->
            val name = parameter.substringBefore('=')
            if (name == "mode") parameter else name
        }

    return "$base?$names"
}
