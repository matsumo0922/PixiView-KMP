package me.matsumo.fanbox.core.ui.extensition

import io.github.aakira.napier.Napier
import kotlinx.cinterop.ExperimentalForeignApi
import me.matsumo.fanbox.core.logs.logger.send
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

class NavigatorExtensionImpl : NavigatorExtension {

    override fun navigateToWebPage(url: String, referrer: String) {
        fun report(isSuccess: Boolean) {
            if (!isSuccess) Napier.w { "Failed to open URL" }

            openUrlLog(
                url = url,
                referrer = referrer,
                isSuccess = isSuccess,
            ).send()
        }

        val destination = NSURL.URLWithString(url) ?: return report(false)

        UIApplication.sharedApplication.openURL(
            url = destination,
            options = emptyMap<Any?, Any?>(),
            completionHandler = ::report,
        )
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun killApp() {
        UIApplication.sharedApplication.performSelector(
            aSelector = NSSelectorFromString("terminateWithSuccess"),
            withObject = null,
        )
    }
}
