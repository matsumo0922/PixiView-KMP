package me.matsumo.fanbox.core.ui.ads

import androidx.compose.runtime.Composable

/** iOS の表示元は提示時に Swift で確認する。 */
private data object IosRewardHost : RewardHost

@Composable
actual fun currentRewardHost(): RewardHost? = IosRewardHost

internal lateinit var rewardLoader: RewardAdLoader
    private set

fun registerRewardAd(bridge: RewardAdBridge, unitId: String) {
    rewardLoader = RewardAdLoader(bridge, unitId)
}

fun invalidateRewardAd() {
    if (::rewardLoader.isInitialized) rewardLoader.invalidate()
}
