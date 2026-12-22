package me.matsumo.fanbox.feature.creator.top.items

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.matsumo.fanbox.core.logs.category.AdsLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.logs.logger.visits
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.creator_download_require_plus_button
import me.matsumo.fanbox.core.resources.creator_download_require_plus_button_ad
import me.matsumo.fanbox.core.resources.creator_download_require_plus_button_ad_over
import me.matsumo.fanbox.core.ui.ads.RewardAdLoader
import me.matsumo.fanbox.core.ui.ads.currentRewardHost
import me.matsumo.fanbox.core.ui.ads.handleRewardAdShowResult
import me.matsumo.fanbox.core.ui.appName
import me.matsumo.fanbox.core.ui.theme.LocalAdsSdkInitialized
import me.matsumo.fanbox.core.ui.theme.bold
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
// 報酬 callback は composition 適用後に dispatch し、ダイアログ離脱時は通知をキャンセルする。
@Suppress("UnnecessaryLaunchedEffect")
fun CreatorTopRewardAdDialog(
    title: String,
    message: String,
    isAbleToReward: Boolean,
    onReward: () -> Unit,
    onClickShowPlus: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val host = currentRewardHost()
    val isAdsSdkInitialized = LocalAdsSdkInitialized.current

    val rewardAdLoader = koinInject<RewardAdLoader>()
    val ready by rewardAdLoader.isReady.collectAsStateWithLifecycle()
    val isRewardAdShowing by rewardAdLoader.isShowing.collectAsStateWithLifecycle()
    val rewardAdShowResult by rewardAdLoader.showResult.collectAsStateWithLifecycle()
    var activeRewardAdRequestId by rememberSaveable { mutableStateOf<Long?>(null) }

    val isRewardAdReady = host != null && ready
    val canStartRewardAd = isAbleToReward && isRewardAdReady
    val canShowRewardAd = canStartRewardAd && isAdsSdkInitialized
    val hasActiveRewardAdRequest = activeRewardAdRequestId != null
    val canRequestRewardAd = canShowRewardAd && !isRewardAdShowing
    val isRewardAdButtonEnabled = canRequestRewardAd && !hasActiveRewardAdRequest
    val shouldShowRewardAdProgress = !ready || isRewardAdShowing
    val isRewardAdProgressVisible = shouldShowRewardAdProgress || hasActiveRewardAdRequest

    SideEffect(
        key1 = isAdsSdkInitialized,
        key2 = ready,
    ) {
        rewardAdLoader.loadRewardAdIfNeeded(isAdsSdkInitialized)
    }

    SideEffect(Unit) {
        if (rewardAdLoader.shouldClearRestoredRequest(activeRewardAdRequestId)) {
            activeRewardAdRequestId = null
        }
    }

    LaunchedEffect(
        key1 = rewardAdShowResult,
        key2 = activeRewardAdRequestId,
    ) {
        handleRewardAdShowResult(
            showResult = rewardAdShowResult,
            activeRequestId = activeRewardAdRequestId,
            consumeShowResult = rewardAdLoader::consumeShowResult,
            onActiveResultConsumed = { isRewardEarned ->
                activeRewardAdRequestId = null

                if (isRewardEarned) {
                    onReward.invoke()
                }
            },
        )
    }

    var reported by rememberSaveable { mutableStateOf(false) }

    if (!isRewardAdShowing) {
        LaunchedEffect(Unit) {
            if (reported) return@LaunchedEffect

            reported = true
            AdsLog.rewardPromptShown(visits.route).send()
        }

        RewardOptions(
            modifier = modifier,
            title = title,
            message = message,
            isAbleToReward = isAbleToReward,
            isRewardAdButtonEnabled = isRewardAdButtonEnabled,
            isRewardAdProgressVisible = isRewardAdProgressVisible,
            onClickShowPlus = {
                AdsLog.rewardPromptSelected("plus").send()
                onClickShowPlus()
            },
            onDismissRequest = {
                AdsLog.rewardPromptSelected("close").send()
                onDismissRequest()
            },
            onShowAd = {
                AdsLog.rewardPromptSelected("watch").send()
                if (host != null) {
                    rewardAdLoader.showRewardAd(host)?.let { activeRewardAdRequestId = it }
                }
            },
        )
    }
}

@Composable
private fun RewardOptions(
    title: String,
    message: String,
    isAbleToReward: Boolean,
    isRewardAdButtonEnabled: Boolean,
    isRewardAdProgressVisible: Boolean,
    onClickShowPlus: () -> Unit,
    onDismissRequest: () -> Unit,
    onShowAd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    text = title,
                    style = MaterialTheme.typography.titleMedium.bold(),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Text(
                    modifier = Modifier.fillMaxWidth(),
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onClickShowPlus,
                    ) {
                        Text(
                            text = stringResource(Res.string.creator_download_require_plus_button, appName),
                        )
                    }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onShowAd,
                        enabled = isRewardAdButtonEnabled,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (isRewardAdProgressVisible) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            }

                            Text(
                                text = stringResource(
                                    if (isAbleToReward) Res.string.creator_download_require_plus_button_ad else Res.string.creator_download_require_plus_button_ad_over,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun RewardAdLoader.shouldClearRestoredRequest(requestId: Long?): Boolean {
    if (requestId == null) return false

    val hasRestoredResult = showResult.value?.requestId == requestId
    return !isShowing.value && !hasRestoredResult
}
