package me.matsumo.fanbox.core.ui.ads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

/** インタースティシャル広告の表示計測、終了、期限を検証する。 */
class ManagedInterstitialTest {
    private val clock = TestTimeSource()
    private val bridge = FakeBridge()

    @Test
    fun impressionIsRequired() = runTest {
        val ad = createAd(this)
        ad.load()

        assertEquals(
            expected = InterstitialAdShowResult.ShowFailed,
            actual = ad.show(),
        )
    }

    @Test
    fun repeatedCallbacksOnlyReloadOnce() = runTest {
        bridge.recordsImpression = true
        verifyShown(createAd(this))
    }

    @Test
    fun expiredInventoryIsNeverPresented() = runTest {
        val ad = createAd(this)
        ad.load()
        verifyExpiration(ad)
    }

    private suspend fun verifyShown(ad: InterstitialAdState) {
        ad.load()

        assertEquals(
            expected = InterstitialAdShowResult.Shown,
            actual = ad.show(),
        )
        assertEquals(2, bridge.loads)
    }

    private suspend fun verifyExpiration(ad: InterstitialAdState) {
        clock += 51.minutes

        assertEquals(
            expected = InterstitialAdShowResult.Expired,
            actual = ad.show(),
        )
        assertEquals(0, bridge.presentations)
    }

    private fun createAd(scope: CoroutineScope) = ManagedInterstitial(
        bridge = bridge,
        unitId = "test",
        scope = scope,
        clock = clock,
    )

    /** 同期的に SDK のコールバックを返す。 */
    private class FakeBridge : InterstitialBridge {
        var loads = 0
        var presentations = 0
        var recordsImpression = false

        override fun load(
            adUnitId: String,
            loaded: () -> Unit,
            failed: () -> Unit,
        ) {
            loads++
            loaded()
        }

        override fun present(impression: () -> Unit, closed: () -> Unit) {
            presentations++

            if (recordsImpression) impression()

            closed()
            closed()
        }

        override fun discard() = Unit
    }
}
