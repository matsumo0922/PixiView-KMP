package me.matsumo.fanbox.core.ui.extensition

import androidx.compose.ui.platform.UriHandler
import me.matsumo.fanbox.core.logs.category.NavigationLog
import me.matsumo.fanbox.core.logs.logger.visits

interface NavigatorExtension {
    /** 投稿本文の自動リンクを計測せずに開く。null の場合は Compose の標準処理を使う。 */
    val postUriHandler: UriHandler? get() = null

    fun navigateToWebPage(url: String, referrer: String)

    /** 支援入口や投稿のブラウザ表示では、iOS は外部アプリに遷移する。 */
    fun navigateToExternalWebPage(url: String) = navigateToWebPage(
        url = url,
        referrer = "",
    )

    fun killApp()
}

/** ブラウザに渡す URL は維持し、ログからクエリとフラグメントを除外する。 */
internal fun openUrlLog(
    url: String,
    referrer: String,
    isSuccess: Boolean,
): NavigationLog.OpenUrl {
    val host = analyticsHost(url)
    val path = url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
    val type = linkType(host, path)
    val pattern = when (type) {
        "plan" -> "/@creator/plans"
        "support" -> "/creators/supporting/@creator"
        else -> ""
    }

    return NavigationLog.openUrl(
        url = if (host == "other") "other" else "https://$host$pattern",
        referrer = referrer.ifBlank { visits.route },
        isSuccess = isSuccess,
        type = type,
    )
}

/** 完全一致の許可ホストと FANBOX の単一サブドメインだけを固定ラベルに変換する。 */
fun analyticsHost(url: String?): String {
    val authority = url?.let { Regex("^https://([^/?#]+)(?:[/?#]|$)").find(it) } ?: return "other"
    val host = authority.groupValues[1].lowercase()

    return when (host) {
        "www.fanbox.cc", "fanbox.cc", "accounts.pixiv.net", "www.pixiv.net" -> host
        else -> if (Regex("[a-z0-9-]+[.]fanbox[.]cc").matches(host)) "creator.fanbox.cc" else "other"
    }
}

private fun linkType(host: String, path: String): String {
    if (host !in setOf("www.fanbox.cc", "fanbox.cc", "creator.fanbox.cc")) return "other"

    return when {
        Regex("(@[^/]+/)?plans(/[0-9]+)?/?").matches(path) -> "plan"
        Regex("creators/supporting/@[^/]+/?").matches(path) -> "support"
        else -> "other"
    }
}
