package me.matsumo.fanbox.feature.welcome.web

import androidx.compose.runtime.Immutable

/** ログイン画面で検知した `/pop` の `mode` クエリ種別。 */
internal enum class WebLoginPopMode(val label: String) {
    /** `mode=register` */
    Register("register"),

    /** `mode=verify` */
    Verify("verify"),

    /** `mode` パラメータが無い、または空。 */
    None("none"),

    /** 上記以外の値。 */
    Other("other"),
}

/** ログイン画面で `/pop` への遷移を検知したときの動作。 */
internal enum class WebLoginPopAction {
    /** 抑止せず WebView で `/pop` をそのまま開かせる。 */
    Allow,

    /** 遷移を抑止してアプリ側のログイン確認へ進む。 */
    Block,

    /** すでに同じ遷移を処理済みのため、追加のログ送信やログイン確認を行わない。 */
    Ignore,
}

/**
 * ログイン画面内で `/pop` の遷移を interceptor と URL 監視で二重に扱わないための状態。
 *
 * [hasHandledPop] は 1 回の試行で `/pop` を処理済みかを表し、[isPopAllowed] はその試行で
 * `/pop` を通したかを表す。
 */
@Immutable
internal data class WebLoginPopState(
    val hasHandledPop: Boolean = false,
    val isPopAllowed: Boolean = false,
)

/** `/pop` 遷移に対する判定結果と次の状態。 */
@Immutable
internal data class WebLoginPopDecision(
    val action: WebLoginPopAction,
    val mode: WebLoginPopMode,
    val nextState: WebLoginPopState,
)

/** `/pop` の URL から `mode` クエリを抽出し、既知の列挙へ分類する。 */
internal fun extractPopMode(url: String?): WebLoginPopMode {
    if (url.isNullOrBlank()) return WebLoginPopMode.None

    val query = url
        .substringAfter('?', missingDelimiterValue = "")
        .substringBefore('#')
    if (query.isEmpty()) return WebLoginPopMode.None

    val rawMode = query
        .split('&')
        .firstOrNull { param -> param.startsWith("mode=") }
        ?.substringAfter('=', missingDelimiterValue = "")
        ?.trim()
        ?.lowercase()
        .orEmpty()

    return when (rawMode) {
        "" -> WebLoginPopMode.None
        "register" -> WebLoginPopMode.Register
        "verify" -> WebLoginPopMode.Verify
        else -> WebLoginPopMode.Other
    }
}

/**
 * ログイン画面で検知した `/pop` への遷移を通すか抑止するかを決める。
 *
 * `mode=verify` かつアプリ側に鍵が無い（[hasAppKey] が false）場合だけ [WebLoginPopAction.Allow] を返し、
 * それ以外は [WebLoginPopAction.Block] を返す。すでに [state] が処理済みの場合は
 * [WebLoginPopAction.Ignore] を返して二重処理を防ぐ。
 */
internal fun decideWebLoginPopAction(
    url: String?,
    hasAppKey: Boolean,
    state: WebLoginPopState,
): WebLoginPopDecision {
    val mode = extractPopMode(url)

    if (state.hasHandledPop) {
        return WebLoginPopDecision(
            action = WebLoginPopAction.Ignore,
            mode = mode,
            nextState = state,
        )
    }

    val shouldAllow = mode == WebLoginPopMode.Verify && !hasAppKey

    return if (shouldAllow) {
        WebLoginPopDecision(
            action = WebLoginPopAction.Allow,
            mode = mode,
            nextState = WebLoginPopState(
                hasHandledPop = true,
                isPopAllowed = true,
            ),
        )
    } else {
        WebLoginPopDecision(
            action = WebLoginPopAction.Block,
            mode = mode,
            nextState = WebLoginPopState(
                hasHandledPop = true,
                isPopAllowed = false,
            ),
        )
    }
}

/** `/login` や pixiv ログイン画面へ戻された場合に、次の試行に向けて `/pop` 判定状態を初期化する。 */
internal fun WebLoginPopState.resetIfLoginPage(url: String?): WebLoginPopState {
    if (!hasHandledPop || url.isNullOrBlank()) return this

    val host = url.urlHost()?.lowercase() ?: return this
    val path = url
        .removePrefix("https://")
        .removePrefix(host)
        .substringBefore('?')
        .substringBefore('#')
    val isFanboxHost = host == "fanbox.cc" || host.endsWith(".fanbox.cc")
    val isFanboxLogin = isFanboxHost && path.startsWith("/login")
    val isPixivLogin = host == "accounts.pixiv.net" || host == "oauth.secure.pixiv.net"

    return if (isFanboxLogin || isPixivLogin) WebLoginPopState() else this
}
