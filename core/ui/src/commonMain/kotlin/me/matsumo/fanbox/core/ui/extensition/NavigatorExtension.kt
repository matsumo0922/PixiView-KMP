package me.matsumo.fanbox.core.ui.extensition

import me.matsumo.fanbox.core.logs.category.NavigationLog

interface NavigatorExtension {
    fun navigateToWebPage(url: String, referrer: String)
    fun killApp()
}

/** ブラウザに渡す URL は維持し、ログからクエリとフラグメントを除外する。 */
internal fun openUrlLog(
    url: String,
    referrer: String,
    isSuccess: Boolean,
): NavigationLog.OpenUrl = NavigationLog.openUrl(
    url = url.substringBefore('?').substringBefore('#'),
    referer = referrer,
    isSuccess = isSuccess,
)
