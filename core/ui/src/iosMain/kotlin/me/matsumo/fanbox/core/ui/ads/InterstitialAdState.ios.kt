package me.matsumo.fanbox.core.ui.ads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope

private var interstitialBridge: InterstitialBridge? = null

fun registerInterstitialBridge(bridge: InterstitialBridge) {
    interstitialBridge = bridge
}

@Composable
actual fun rememberInterstitialAdState(adUnitId: String, enable: Boolean): InterstitialAdState {
    val scope = rememberCoroutineScope()
    val state = remember(adUnitId, enable) {
        ManagedInterstitial(
            bridge = if (enable) interstitialBridge else null,
            unitId = adUnitId,
            scope = scope,
        )
    }

    DisposableEffect(state) {
        onDispose { state.dispose() }
    }

    return state
}
