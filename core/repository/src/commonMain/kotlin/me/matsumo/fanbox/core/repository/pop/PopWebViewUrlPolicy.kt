package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.pop.FanboxPopError

/** PoP の予備手続き WebView で開く URL を組み立てる。 */
fun popFallbackUrlOf(requiredError: FanboxPopError): String {
    val mode = if (requiredError == FanboxPopError.KEY_REGISTRATION_REQUIRED) "register" else "verify"

    return "https://www.fanbox.cc/pop?mode=$mode&return_to=https%3A%2F%2Fwww.fanbox.cc%2Fcreators%2Ffind"
}

/** URL が FANBOX の `/pop` ページを指しているかを判定する。 */
fun isFanboxPopUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false

    val host = urlHostOf(url) ?: return false
    if (!isFanboxHost(host)) return false

    val path = urlPathOf(url, host)

    return path == "/pop" || path.startsWith("/pop/")
}

/**
 * PoP 予備手続き WebView の遷移評価に使う状態と結果。
 *
 * [hasVisitedLogin] は一度でもログイン画面へ遷移したかを表し、ログイン途中に経由する
 * FANBOX のページを想定外ページとして閉じないために保持する。
 * [isOnLoginFlow] は現在ログイン手続きの画面にいるかを表し、再ログイン案内の表示に使う。
 */
data class PopWebViewNavigationState(
    val hasVisitedLogin: Boolean = false,
    val isOnLoginFlow: Boolean = false,
    val outcome: PopFallbackOutcome? = null,
)

/**
 * PoP 予備手続き WebView が遷移した URL から次の状態と終了判定を行う。
 *
 * - ログイン画面（`/login`、`accounts.pixiv.net`、`oauth.secure.pixiv.net`）へ移ったらシートを閉じず継続する
 * - ログアウト（`/logout`）へ移ったら [PopFallbackOutcome.LoginRedirect] で終了する
 * - 戻り先として指定した `/creators/find` へ移ったら [PopFallbackOutcome.Returned] で終了する
 * - `/pop` にいる間は継続し、ログイン案内を閉じる
 * - それ以外の FANBOX ページは、ログインを経由したあとなら継続し、未経由なら [PopFallbackOutcome.UnexpectedPage] とする
 * - それ以外の外部ホストは状態を保ったまま継続する
 */
fun evaluatePopWebViewUrl(
    url: String?,
    previous: PopWebViewNavigationState = PopWebViewNavigationState(),
): PopWebViewNavigationState {
    if (url.isNullOrBlank()) return previous.copy(outcome = null)

    val host = urlHostOf(url) ?: return previous.copy(outcome = null)
    val path = urlPathOf(url, host)

    if (host == "accounts.pixiv.net" || host == "oauth.secure.pixiv.net") {
        return PopWebViewNavigationState(
            hasVisitedLogin = true,
            isOnLoginFlow = true,
            outcome = null,
        )
    }

    if (!isFanboxHost(host)) return previous.copy(outcome = null)

    return evaluatePopWebViewPath(path, previous)
}

/**
 * `www.fanbox.cc` 上のパス（`location.pathname`）から次の状態と終了判定を行う。
 *
 * SPA の `history.pushState` / `replaceState` / `popstate` で URL が変わった場合の判定にも使う。
 */
fun evaluatePopWebViewPath(
    path: String?,
    previous: PopWebViewNavigationState = PopWebViewNavigationState(),
): PopWebViewNavigationState {
    if (path.isNullOrBlank()) return previous.copy(outcome = null)

    val normalizedPath = path
        .substringBefore('?')
        .substringBefore('#')
        .trimEnd('/')

    return when {
        normalizedPath.matchesSegment("/pop") -> previous.copy(
            isOnLoginFlow = false,
            outcome = null,
        )

        normalizedPath.matchesSegment("/login") -> PopWebViewNavigationState(
            hasVisitedLogin = true,
            isOnLoginFlow = true,
            outcome = null,
        )

        normalizedPath.matchesSegment("/logout") -> previous.copy(
            isOnLoginFlow = false,
            outcome = PopFallbackOutcome.LoginRedirect,
        )

        normalizedPath == "/creators/find" -> previous.copy(
            isOnLoginFlow = false,
            outcome = PopFallbackOutcome.Returned,
        )

        previous.hasVisitedLogin -> previous.copy(outcome = null)

        else -> previous.copy(outcome = PopFallbackOutcome.UnexpectedPage)
    }
}

/**
 * 単発の URL から終了判定だけを返す簡易ラッパー。
 */
fun classifyPopWebViewUrl(url: String?): PopFallbackOutcome? = evaluatePopWebViewUrl(url).outcome

/**
 * 単発のパスから終了判定だけを返す簡易ラッパー。
 */
fun classifyPopWebViewPath(path: String?): PopFallbackOutcome? = evaluatePopWebViewPath(path).outcome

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
