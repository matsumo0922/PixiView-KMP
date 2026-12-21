package me.matsumo.fanbox.core.ui.ads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 一度だけ表示できる広告の SDK 操作。コールバックはメインスレッドで通知する。 */
interface InterstitialBridge {
    fun load(
        adUnitId: String,
        loaded: () -> Unit,
        failed: () -> Unit,
    )

    fun present(impression: () -> Unit, closed: () -> Unit)
    fun discard()
}

/** 表示の成否と画面の終了を分け、表示計測後も画面を閉じるまで次の広告を要求しない。 */
internal class ManagedInterstitial(
    private val bridge: InterstitialBridge?,
    private val unitId: String,
    private val scope: CoroutineScope,
    private val clock: TimeSource = TimeSource.Monotonic,
) : InterstitialAdState {
    private var loadedAt: TimeMark? = null
    private var loading = false
    private var disposed = false
    private var attempts = 0
    private var requestId = 0L
    private var retry: Job? = null
    private var showing: CompletableDeferred<InterstitialAdShowResult>? = null

    override fun load() {
        val busy = loading || showing != null || loadedAt != null
        val unavailable = disposed || bridge == null || retry?.isActive == true

        if (busy || unavailable) return

        val id = ++requestId
        loading = true

        bridge?.load(
            adUnitId = unitId,
            loaded = { loaded(id) },
            failed = { failed(id) },
        )
    }

    private fun loaded(id: Long) {
        if (id != requestId || !loading) return

        loading = false
        attempts = 0
        loadedAt = clock.markNow()
    }

    private fun failed(id: Long) {
        if (id != requestId || !loading) return

        loading = false
        attempts++

        if (attempts > 3) return

        retry = scope.launch {
            delay((30 shl (attempts - 1)).seconds)
            retry = null
            load()
        }
    }

    override suspend fun show(): InterstitialAdShowResult {
        if (disposed || bridge == null) return InterstitialAdShowResult.Disabled
        if (showing != null) return InterstitialAdShowResult.ShowFailed

        val stamp = loadedAt ?: return unavailable()
        loadedAt = null

        if (stamp.elapsedNow() >= AD_EXPIRATION_DURATION) {
            bridge.discard()
            load()

            return InterstitialAdShowResult.Expired
        }

        val result = CompletableDeferred<InterstitialAdShowResult>()
        showing = result

        bridge.present(
            impression = { result.complete(InterstitialAdShowResult.Shown) },
            closed = { closed(result) },
        )

        return result.await()
    }

    private fun unavailable(): InterstitialAdShowResult {
        val failed = !loading && attempts > 0

        load()

        return if (failed) InterstitialAdShowResult.LoadFailed else InterstitialAdShowResult.Loading
    }

    private fun closed(result: CompletableDeferred<InterstitialAdShowResult>) {
        if (showing !== result) return

        result.complete(InterstitialAdShowResult.ShowFailed)
        showing = null
        load()
    }

    fun dispose() {
        disposed = true
        requestId++
        retry?.cancel()
        showing?.complete(InterstitialAdShowResult.Disabled)
        showing = null
        bridge?.discard()
    }
}
