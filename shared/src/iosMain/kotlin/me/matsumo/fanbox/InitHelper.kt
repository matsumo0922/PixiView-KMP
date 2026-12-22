package me.matsumo.fanbox

import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import io.github.aakira.napier.DebugAntilog
import io.github.aakira.napier.Napier
import kotlinx.cinterop.ExperimentalForeignApi
import me.matsumo.fanbox.core.common.util.CrashReporter
import me.matsumo.fanbox.core.common.util.registerCrashReporter
import me.matsumo.fanbox.core.logs.category.PrivacyLog
import me.matsumo.fanbox.core.logs.logger.AnalyticsReporter
import me.matsumo.fanbox.core.logs.logger.registerAnalyticsReporter
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.repository.ContinuedDownload
import me.matsumo.fanbox.core.repository.registerContinuedDownload
import me.matsumo.fanbox.core.ui.ads.InterstitialBridge
import me.matsumo.fanbox.core.ui.ads.RewardAdBridge
import me.matsumo.fanbox.core.ui.ads.registerInterstitialBridge
import me.matsumo.fanbox.core.ui.ads.registerRewardAd
import me.matsumo.fanbox.di.applyModules
import me.matsumo.fanbox.feature.service.di.newContentCheckModule
import okio.Path.Companion.toPath
import org.koin.core.context.startKoin
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import kotlin.experimental.ExperimentalNativeApi

fun initCrashReporter(reporter: CrashReporter) {
    registerCrashReporter(reporter)
}

fun initAnalyticsReporter(reporter: AnalyticsReporter) {
    registerAnalyticsReporter(reporter)
}

fun initContinuedDownload(bridge: ContinuedDownload) {
    registerContinuedDownload(bridge)
}

fun initInterstitial(bridge: InterstitialBridge) {
    registerInterstitialBridge(bridge)
}

fun initReward(bridge: RewardAdBridge) {
    registerRewardAd(bridge, BuildKonfig.ADMOB_IOS_REWARD_AD_UNIT_ID)
}

fun initKoin() {
    startKoin {
        applyModules()
        modules(newContentCheckModule)
    }
}

@OptIn(ExperimentalNativeApi::class)
fun initNapier() {
    if (Platform.isDebugBinary) {
        Napier.base(
            antilog = DebugAntilog(),
        )
    }
}

@OptIn(ExperimentalForeignApi::class, ExperimentalCoilApi::class)
fun initCoil() {
    val fileManager = NSFileManager.defaultManager

    val cacheDir = NSSearchPathForDirectoriesInDomains(
        directory = NSCachesDirectory,
        domainMask = NSUserDomainMask,
        expandTilde = true,
    )

    val imageCacheDir = cacheDir.first().toString() + "/image_cache"

    if (!fileManager.fileExistsAtPath(imageCacheDir)) {
        fileManager.createDirectoryAtPath(imageCacheDir, withIntermediateDirectories = true, attributes = null, error = null)
    }

    SingletonImageLoader.setSafe {
        ImageLoader.Builder(it)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(it, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(imageCacheDir.toPath())
                    .maxSizePercent(0.02)
                    .build()
            }
            .components {
                add(KtorNetworkFetcherFactory())
            }
            .crossfade(true)
            .build()
    }
}

fun reportConsent(trigger: String, result: String) {
    PrivacyLog.consentResult(trigger = trigger, result = result).send()
}
