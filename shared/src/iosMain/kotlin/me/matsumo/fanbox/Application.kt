package me.matsumo.fanbox

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import io.github.aakira.napier.Napier
import kotlinx.collections.immutable.toImmutableMap
import me.matsumo.fanbox.core.ui.ads.LocalBannerFactory
import me.matsumo.fanbox.core.ui.ads.LocalPrivacyOptions
import me.matsumo.fanbox.core.ui.ads.invalidateRewardAd
import org.koin.compose.KoinContext
import platform.UIKit.UIViewController

private val adsReady = mutableStateOf(false)

internal val adPromptComplete = mutableStateOf(false)
private val privacyOptions = mutableStateOf<(() -> Unit)?>(null)
internal var adConsent: AdConsentBridge? = null
    private set

/** 表示中の画面で広告の同意と再設定を扱う。 */
interface AdConsentBridge {
    fun update(unlocked: Boolean, privileged: Boolean)
    fun privacyOptions()
}

fun registerAdConsent(bridge: AdConsentBridge) {
    adConsent = bridge
}

fun updateAdPermission(
    ready: Boolean,
    promptComplete: Boolean,
    optionsRequired: Boolean,
) {
    if (!ready) invalidateRewardAd()

    adsReady.value = ready
    adPromptComplete.value = promptComplete
    privacyOptions.value = if (optionsRequired) adConsent?.let { it::privacyOptions } else null
}

@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
// Swift 側の呼び出し変更と iOS 起動確認を伴う命名・引数の整理を別対応で追跡する: https://github.com/matsumo0922/PixiView-KMP/issues/164
@Suppress("FunctionNaming", "UnusedParameter")
fun MainViewController(
    topSafeArea: Float,
    bottomSafeArea: Float,
    requestReview: () -> Unit,
    createBanner: ((Double) -> Unit) -> UIViewController,
    iosUis: Map<String, () -> UIViewController?>,
) = ComposeUIViewController {
    KoinContext {
        Napier.d { "MainViewController: ${iosUis.size}" }

        CompositionLocalProvider(
            LocalBannerFactory provides createBanner,
            LocalPrivacyOptions provides privacyOptions.value,
        ) {
            PixiViewApp(
                modifier = Modifier.fillMaxSize(),
                windowSize = calculateWindowSizeClass().widthSizeClass,
                onRequestReview = { requestReview() },
                isAdsSdkInitialized = adsReady.value,
                nativeViews = iosUis.toImmutableMap(),
            )
        }
    }
}
