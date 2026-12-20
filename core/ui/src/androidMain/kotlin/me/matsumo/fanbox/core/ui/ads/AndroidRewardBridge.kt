package me.matsumo.fanbox.core.ui.ads

import android.app.Activity
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import io.github.aakira.napier.Napier

/** 表示操作を行う Activity。 */
private class AndroidRewardHost(val activity: Activity) : RewardHost

@Composable
actual fun currentRewardHost(): RewardHost? = LocalActivity.current?.let(::AndroidRewardHost)

/** 表示を開始した広告と次の読み込みを分けて保持する。 */
internal class AndroidRewardBridge(private val context: Context) : RewardAdBridge {
    private var ad: RewardedAd? = null
    private var generation = 0L

    override fun load(
        unitId: String,
        loaded: () -> Unit,
        failed: () -> Unit,
    ) {
        val id = ++generation
        val callback = object : RewardedAdLoadCallback() {
            override fun onAdLoaded(rewardedAd: RewardedAd) {
                if (id != generation) return

                ad = rewardedAd
                loaded()
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                if (id != generation) return

                Napier.w { "Reward ad load failed (code=${error.code})" }
                failed()
            }
        }

        RewardedAd.load(context, unitId, AdRequest.Builder().build(), callback)
    }

    override fun present(
        host: RewardHost,
        earned: () -> Unit,
        dismissed: () -> Unit,
        failed: () -> Unit,
    ) {
        val current = ad ?: return failed()
        val activity = (host as AndroidRewardHost).activity
        ad = null
        current.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                current.fullScreenContentCallback = null
                Napier.w { "Reward ad presentation failed (code=${error.code})" }
                failed()
            }

            override fun onAdDismissedFullScreenContent() {
                current.fullScreenContentCallback = null
                dismissed()
            }
        }

        runCatching { current.show(activity) { earned() } }.onFailure { error ->
            current.fullScreenContentCallback = null
            Napier.w { "Reward ad presentation failed (${error::class.simpleName})" }
            failed()
        }
    }

    override fun discard() {
        generation++
        ad = null
    }
}
