package me.matsumo.fanbox.core.model

private val errorCodePattern = Regex("\"error\"\\s*:\\s*\"([^\"]*)\"")
private val redirectToPattern = Regex("\"redirectTo\"\\s*:\\s*\"([^\"]*)\"")

/**
 * FANBOX 自身が返した HTTP 403 の本文から、拒否の理由を判別できる情報だけを取り出した文字列を返す。
 *
 * 本文の `error` と、`body.redirectTo` の URL を返す。URL の query は値を捨てて名前だけを残す。
 * 値に一時的な token が入っていても、クラッシュレポート基盤へ送らないため。
 * 本文は途中で切られている場合があるため、JSON として解析せずに該当する項目だけを探す。
 */
fun forbiddenDiagnosticOf(rawBody: String?): String {
    val body = rawBody.orEmpty().replace("\\/", "/")
    val errorCode = errorCodePattern.find(body)?.groupValues?.get(1)
    val redirectTo = redirectToPattern.find(body)?.groupValues?.get(1)?.let(::withoutQueryValues)

    return "error=$errorCode, redirectTo=$redirectTo"
}

private fun withoutQueryValues(url: String): String {
    val base = url.substringBefore('?')
    val query = url.substringAfter('?', missingDelimiterValue = "")

    if (query.isEmpty()) return base

    val names = query
        .split('&')
        .joinToString("&") { it.substringBefore('=') }

    return "$base?$names"
}
