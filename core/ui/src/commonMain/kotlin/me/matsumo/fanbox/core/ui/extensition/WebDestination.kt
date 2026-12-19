package me.matsumo.fanbox.core.ui.extensition

/** iOS がリンクを開く先。解釈できない URL は OS に渡さない。 */
internal enum class WebDestination {
    InApp,
    External,
    Invalid,
}

/** 解析済みの URL と、利用者が外部ブラウザを指定したかどうかから遷移先を決める。 */
internal fun webDestination(
    scheme: String?,
    host: String?,
    path: String?,
    forceExternal: Boolean,
): WebDestination {
    val protocol = scheme?.lowercase()
    if (protocol.isNullOrBlank()) return WebDestination.Invalid
    if (protocol != "http" && protocol != "https") return WebDestination.External
    if (host.isNullOrBlank()) return WebDestination.Invalid

    val requiresExternal = when (host.lowercase()) {
        "apps.apple.com", "play.google.com" -> true
        "www.fanbox.cc", "fanbox.cc" -> path.orEmpty().isAccountOrPlanPage()
        else -> false
    }

    return if (forceExternal || requiresExternal) WebDestination.External else WebDestination.InApp
}

private fun String.isAccountOrPlanPage(): Boolean {
    val path = removeSuffix("/")

    return when (path) {
        "/user/settings", "/notifications/settings" -> true
        else -> path.matches(Regex("/creators/supporting/@[^/]+|/@[^/]+/plans/[^/]+"))
    }
}
