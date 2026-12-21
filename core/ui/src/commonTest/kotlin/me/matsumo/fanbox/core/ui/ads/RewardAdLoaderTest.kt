package me.matsumo.fanbox.core.ui.ads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

/** 同意の更新、期限切れ、表示終了の競合を検証する。 */
class RewardAdLoaderTest {
    private val clock = TestTimeSource()
    private val bridge = Bridge()

    @Test
    fun invalidatedLoadCannotReplaceCurrentRequest() = runTest {
        val loader = start(backgroundScope)
        invalidateAndReload(loader)
        assertFalse(loader.isReady.value)
    }

    private fun invalidateAndReload(loader: RewardAdLoader) {
        val stale = bridge.loaded

        loader.invalidate()
        loader.loadRewardAdIfNeeded(true)
        stale()
    }

    @Test
    fun expiredAdIsReplacedBeforePresentation() = runTest {
        val loader = start(backgroundScope)
        bridge.loaded()
        verifyExpired(loader)
    }

    private fun verifyExpired(loader: RewardAdLoader) {
        clock += 51.minutes

        assertNull(loader.showRewardAd(bridge))
        assertEquals(
            expected = 2,
            actual = bridge.loads,
        )
    }

    @Test
    fun duplicateDismissalCannotPublishConsumedResult() = runTest {
        val loader = start(backgroundScope)
        earnAndConsume(loader)
        assertNull(loader.showResult.value)
    }

    private fun earnAndConsume(loader: RewardAdLoader) {
        bridge.loaded()
        val id = requireNotNull(loader.showRewardAd(bridge))

        bridge.earned()
        assertNull(loader.showResult.value)
        bridge.dismissed()

        val result = RewardAdShowResult(
            requestId = id,
            isRewardEarned = true,
        )

        assertEquals(
            expected = result,
            actual = loader.showResult.value,
        )
        loader.consumeShowResult(result)
        bridge.dismissed()
    }

    private fun start(scope: CoroutineScope): RewardAdLoader {
        val loader = RewardAdLoader(
            bridge = bridge,
            unitId = "test",
            scope = scope,
            clock = clock,
        )

        loader.loadRewardAdIfNeeded(true)

        return loader
    }

    /** コールバックの順序をテストから制御する。 */
    private class Bridge :
        RewardAdBridge,
        RewardHost {
        var loads = 0
        lateinit var loaded: () -> Unit
        lateinit var earned: () -> Unit
        lateinit var dismissed: () -> Unit

        override fun load(
            unitId: String,
            loaded: () -> Unit,
            failed: () -> Unit,
        ) {
            loads++
            this.loaded = loaded
        }

        override fun present(
            host: RewardHost,
            earned: () -> Unit,
            dismissed: () -> Unit,
            failed: () -> Unit,
        ) {
            this.earned = earned
            this.dismissed = dismissed
        }

        override fun discard() = Unit
    }
}
