package me.matsumo.fanbox.core.ui.extensition

import androidx.compose.ui.platform.UriHandler
import io.github.aakira.napier.Napier
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.logs.logger.send
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/** iOS のリンク遷移を担当し、明示的な操作だけを記録する。 */
class NavigatorExtensionImpl : NavigatorExtension {
    private val scope: CoroutineScope = MainScope()

    override val postUriHandler = object : UriHandler {
        override fun openUri(uri: String) {
            open(
                url = uri,
                referrer = null,
                forceExternal = false,
            )
        }
    }

    override fun navigateToWebPage(url: String, referrer: String) {
        open(
            url = url,
            referrer = referrer,
            forceExternal = false,
        )
    }

    override fun navigateToExternalWebPage(url: String) {
        open(
            url = url,
            referrer = "",
            forceExternal = true,
        )
    }

    private fun open(
        url: String,
        referrer: String?,
        forceExternal: Boolean,
    ) {
        scope.launch {
            openLink(
                url = url,
                forceExternal = forceExternal,
                report = { success ->
                    reportResult(
                        url = url,
                        referrer = referrer,
                        success = success,
                    )
                },
            )
        }
    }

    private fun reportResult(
        url: String,
        referrer: String?,
        success: Boolean,
    ) {
        if (!success) Napier.w { "Failed to open URL" }

        if (referrer == null) return

        openUrlLog(
            url = url,
            referrer = referrer,
            isSuccess = success,
        ).send()
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun killApp() {
        UIApplication.sharedApplication.performSelector(
            aSelector = NSSelectorFromString("terminateWithSuccess"),
            withObject = null,
        )
    }
}

private suspend fun openLink(
    url: String,
    forceExternal: Boolean,
    report: (Boolean) -> Unit,
) {
    val destination = NSURL.URLWithString(url) ?: return report(false)

    val target = webDestination(
        scheme = destination.scheme,
        host = destination.host,
        path = destination.path,
        forceExternal = forceExternal,
    )

    when (target) {
        WebDestination.Invalid -> report(false)

        WebDestination.InApp -> presentSafari(destination, report)

        WebDestination.External -> UIApplication.sharedApplication.openURL(
            url = destination,
            options = emptyMap<Any?, Any?>(),
            completionHandler = report,
        )
    }
}
