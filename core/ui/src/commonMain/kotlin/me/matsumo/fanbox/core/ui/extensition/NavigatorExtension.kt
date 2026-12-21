package me.matsumo.fanbox.core.ui.extensition

import androidx.compose.ui.platform.UriHandler
import me.matsumo.fanbox.core.logs.category.NavigationLog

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
): NavigationLog.OpenUrl = NavigationLog.openUrl(
    url = url.substringBefore('?').substringBefore('#'),
    referrer = referrer,
    isSuccess = isSuccess,
)
