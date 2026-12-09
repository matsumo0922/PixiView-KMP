package me.matsumo.fanbox.core.repository.pop

/** URL が FANBOX の `/pop` ページを指しているかを判定する。 */
fun isFanboxPopUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false

    val host = urlHostOf(url) ?: return false
    if (!isFanboxHost(host)) return false

    val path = urlPathOf(url, host)

    return path == "/pop" || path.startsWith("/pop/")
}

/**
 * 記録用に URL のパスを既知の短い表現（先頭 1〜2 段、クエリなし）へ丸める。
 *
 * 未知のパスやユーザー固有のパスは `other` とし、URL に含まれうる個人識別情報を記録に載せない。
 */
fun sanitizePopLastPath(url: String?): String {
    if (url.isNullOrBlank()) return "none"

    val host = urlHostOf(url) ?: return "other"
    val path = urlPathOf(url, host).trimEnd('/')

    return when {
        isFanboxHost(host) -> sanitizeFanboxPath(path)
        host == "accounts.pixiv.net" && path.matchesSegment("/login") -> "/login"
        else -> "other"
    }
}

private fun sanitizeFanboxPath(path: String): String = when {
    path.isEmpty() || path == "/" -> "/"
    path.matchesSegment("/pop") -> "/pop"
    path.matchesSegment("/login") -> "/login"
    path.matchesSegment("/logout") -> "/logout"
    path == "/creators/find" -> "/creators/find"
    else -> "other"
}

private fun String.matchesSegment(prefix: String): Boolean = this == prefix || startsWith("$prefix/")

/**
 * WebView の JS 観測から受け取った `error` 値を、fankt と同じ規則（`[a-z][a-z_]{2,31}`）でサニタイズする。
 *
 * 空または null は `null`、規則に合わない文字列は `"other"` を返す。
 */
fun sanitizePopErrorCode(raw: String?): String? {
    if (raw.isNullOrEmpty()) return null

    return if (POP_ERROR_CODE_REGEX.matches(raw)) raw else "other"
}

private fun urlHostOf(url: String): String? {
    if (!url.startsWith("https://")) return null

    return url.removePrefix("https://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .lowercase()
}

private fun urlPathOf(url: String, host: String): String {
    val afterScheme = url.removePrefix("https://")
    val slashIndex = afterScheme.indexOf('/')
    if (slashIndex < 0 || slashIndex < host.length) return "/"

    return afterScheme.substring(slashIndex)
        .substringBefore('?')
        .substringBefore('#')
}

private fun isFanboxHost(host: String): Boolean = host == "fanbox.cc" || host.endsWith(".fanbox.cc")

private val POP_ERROR_CODE_REGEX = Regex("^[a-z][a-z_]{2,31}$")
