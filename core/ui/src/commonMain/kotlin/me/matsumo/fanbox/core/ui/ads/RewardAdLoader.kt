package me.matsumo.fanbox.core.ui.ads

import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.logs.category.AdsLog
import me.matsumo.fanbox.core.logs.logger.send
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 表示時だけプラットフォームの画面を渡す。 */
interface RewardHost

@Composable
expect fun currentRewardHost(): RewardHost?

/** SDK の広告を 1 件保持し、報酬獲得と画面終了を別々に通知する。 */
interface RewardAdBridge {
    fun load(
        unitId: String,
        loaded: () -> Unit,
        failed: () -> Unit,
    )

    fun present(
        host: RewardHost,
        earned: () -> Unit,
        dismissed: () -> Unit,
        failed: () -> Unit,
    )

    fun discard()
}

/** メインスレッドでロードと表示の要求を区別し、画面の再生成をまたいで結果を保持する。 */
class RewardAdLoader(
    private val bridge: RewardAdBridge,
    private val unitId: String,
    private val scope: CoroutineScope = MainScope(),
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private val ready = MutableStateFlow(false)
    private val showing = MutableStateFlow(false)
    private val result = MutableStateFlow<RewardAdShowResult?>(null)
    val isReady = ready.asStateFlow()
    val isShowing = showing.asStateFlow()
    val showResult = result.asStateFlow()

    private var enabled = false
    private var loading = false
    private var generation = 0L
    private var requestId = 0L
    private var stamp: TimeMark? = null
    private var timer: Job? = null

    fun loadRewardAdIfNeeded(isAdsSdkInitialized: Boolean) {
        if (!isAdsSdkInitialized) {
            invalidate()
            return
        }

        enabled = true
        load(0)
    }

    fun invalidate() {
        enabled = false
        generation++
        loading = false
        clear()
    }

    private fun clear() {
        timer?.cancel()
        timer = null
        ready.value = false
        stamp = null
        bridge.discard()
    }

    private fun load(attempt: Int) {
        val busy = loading || ready.value || showing.value

        if (!enabled || busy) return

        timer?.cancel()
        loading = true
        val id = ++generation

        bridge.load(
            unitId = unitId,
            loaded = { loaded(id) },
            failed = { failed(id, attempt) },
        )
    }

    private fun loaded(id: Long) {
        if (id != generation || !loading) return

        loading = false
        stamp = clock.markNow()
        ready.value = true
        timer = scope.launch {
            delay(AD_EXPIRATION_DURATION)
            if (id == generation) clear()
        }
    }

    private fun failed(id: Long, attempt: Int) {
        if (id != generation || !loading) return

        loading = false

        if (attempt >= 5) return

        timer = scope.launch {
            delay((1 shl attempt).seconds)
            if (id == generation) load(attempt + 1)
        }
    }

    fun showRewardAd(host: RewardHost): Long? {
        val loadedAt = stamp ?: return null

        if (loadedAt.elapsedNow() >= AD_EXPIRATION_DURATION) {
            clear()
            load(0)
            return null
        }

        if (!showing.compareAndSet(false, true)) return null

        timer?.cancel()
        ready.value = false
        stamp = null
        val id = ++requestId
        val state = RewardAdShowState()

        bridge.present(
            host = host,
            earned = state::recordRewardEarned,
            dismissed = {
                complete(
                    id = id,
                    earned = state.completeByDismissal(),
                    failed = false,
                )
            },
            failed = {
                complete(
                    id = id,
                    earned = state.completeWithoutReward(),
                    failed = true,
                )
            },
        )

        return id
    }

    private fun complete(
        id: Long,
        earned: Boolean?,
        failed: Boolean,
    ) {
        if (earned == null || id != requestId) return

        AdsLog.rewardResult(
            result = rewardLabel(earned, failed),
        ).send()

        // 復元時に表示要求が孤立したと誤判定しないよう、表示中フラグより先に結果を更新する。
        result.value = RewardAdShowResult(id, earned)
        showing.value = false
        load(0)
    }

    fun consumeShowResult(showResult: RewardAdShowResult) {
        result.compareAndSet(showResult, null)
    }
}

internal fun rewardLabel(earned: Boolean, failed: Boolean): String = when {
    failed -> "show_failed"
    earned -> "earned"
    else -> "not_earned"
}
