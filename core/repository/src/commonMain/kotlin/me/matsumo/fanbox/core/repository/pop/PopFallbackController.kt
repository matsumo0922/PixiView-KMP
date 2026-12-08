package me.matsumo.fanbox.core.repository.pop

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import me.matsumo.fankt.fanbox.pop.FanboxPopError

/**
 * repository 層から UI ホストへ PoP の予備手続き（WebView シート）の表示を依頼し、結果を待つ仲介役。
 *
 * UI ホストが前面に無い場合と、ログイン WebView を表示中の場合はシートを出さず即座に [PopFallbackOutcome.Skipped] を返す。
 * 呼び出し元が取り消された場合は `finally` で必ずシートを閉じる。
 */
class PopFallbackController {

    private val _activeRequest = MutableStateFlow<PopFallbackRequest?>(null)
    val activeRequest: StateFlow<PopFallbackRequest?> = _activeRequest.asStateFlow()

    private val isUiHostForeground = MutableStateFlow(false)
    private val isWelcomeWebVisible = MutableStateFlow(false)

    /** UI ホストの前面状態を更新する。ホストが破棄される場合は進行中の要求も閉じた扱いで終了させる。 */
    fun setUiHostForeground(isForeground: Boolean) {
        isUiHostForeground.value = isForeground
    }

    /** UI ホストが破棄されたときに呼び、待ち続けている要求を閉じる。 */
    fun onUiHostDisposed() {
        isUiHostForeground.value = false
        _activeRequest.value?.onComplete?.invoke(
            PopFallbackSheetResult(
                report = PopFallbackReport(outcome = PopFallbackOutcome.Closed),
            ),
        )
    }

    /** ログイン WebView の表示状態を更新する。表示中は予備手続きのシートを出さない。 */
    fun setWelcomeWebVisible(isVisible: Boolean) {
        isWelcomeWebVisible.value = isVisible
    }

    /**
     * WebView シートの表示を依頼して結果を待つ。
     *
     * 前面に UI が無い場合やログイン画面表示中は待たずに [PopFallbackOutcome.Skipped] を返す。
     */
    suspend fun requestFallback(
        requiredError: FanboxPopError,
        initialCookies: List<FanboxCookieRecord>,
    ): PopFallbackSheetResult {
        val canPresentSheet = isUiHostForeground.value && !isWelcomeWebVisible.value
        if (!canPresentSheet) {
            return PopFallbackSheetResult(
                report = PopFallbackReport(outcome = PopFallbackOutcome.Skipped),
            )
        }

        val deferred = CompletableDeferred<PopFallbackSheetResult>()
        val request = PopFallbackRequest(
            requiredError = requiredError,
            initialCookies = initialCookies,
            onComplete = { result -> deferred.complete(result) },
        )

        _activeRequest.value = request

        return try {
            deferred.await()
        } finally {
            _activeRequest.compareAndSet(request, null)
        }
    }
}
