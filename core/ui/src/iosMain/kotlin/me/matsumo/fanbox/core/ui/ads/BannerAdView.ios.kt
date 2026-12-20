package me.matsumo.fanbox.core.ui.ads

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitViewController
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import me.matsumo.fanbox.core.ui.theme.LocalAdsSdkInitialized
import platform.UIKit.UIViewController

/** SDK が算出した広告の高さを Compose に通知するバナーの生成元。 */
val LocalBannerFactory = staticCompositionLocalOf<((Double) -> Unit) -> UIViewController> {
    error("Missing banner factory")
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun BannerAdView(modifier: Modifier) {
    if (LocalAdsSdkInitialized.current) {
        val createBanner = LocalBannerFactory.current
        var height by remember { mutableStateOf(1.dp) }

        UIKitViewController(
            modifier = modifier.height(height),
            factory = { createBanner { height = it.dp } },
        )
    }
}
