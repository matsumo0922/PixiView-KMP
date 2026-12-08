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
    private val isSuppressed = MutableStateFlow(false)

    /** このプロセス内で以後の予備手続きシートを抑止する。予備手続き成功後の再送が 403 だった場合に呼ぶ。 */
    fun suppressForProcess() {
        isSuppressed.value = true
    }

    /** プロセス内の抑止を解除する。ログアウトまたはログインし直したときに呼ぶ。 */
    fun clearSuppression() {
        isSuppressed.value = false
    }

    /** UI ホストの前面状態を更新する。 */
    fun setUiHostForeground(isForeground: Boolean) {
        isUiHostForeground.value = isForeground
    }

    /**
     * UI ホストが破棄されたときに呼び、前面状態を false に戻す。
     *
     * 画面回転などの構成変更で Activity が作り直される場合も呼ばれるため、進行中の要求は
     * 完了させずに保持し、再生成された UI ホストがシートを出し直せるようにする。
     */
    fun onUiHostDisposed() {
        isUiHostForeground.value = false
    }

    /** ログイン WebView の表示状態を更新する。表示中は予備手続きのシートを出さない。 */
    fun setWelcomeWebVisible(isVisible: Boolean) {
        isWelcomeWebVisible.value = isVisible
    }

    /**
     * WebView シートの表示を依頼して結果を待つ。
     *
     * プロセス内で抑止中なら [PopFallbackOutcome.Suppressed]、前面に UI が無い・ログイン画面表示中・
     * または別の要求が進行中なら [PopFallbackOutcome.Skipped] を待たずに返す。
     */
    suspend fun requestFallback(
        requiredError: FanboxPopError,
        initialCookies: List<FanboxCookieRecord>,
    ): PopFallbackSheetResult {
        if (isSuppressed.value) {
            return PopFallbackSheetResult(
                report = PopFallbackReport(outcome = PopFallbackOutcome.Suppressed),
            )
        }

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

        if (!_activeRequest.compareAndSet(null, request)) {
            return PopFallbackSheetResult(
                report = PopFallbackReport(outcome = PopFallbackOutcome.Skipped),
            )
        }

        return try {
            deferred.await()
        } finally {
            _activeRequest.compareAndSet(request, null)
        }
    }
}
