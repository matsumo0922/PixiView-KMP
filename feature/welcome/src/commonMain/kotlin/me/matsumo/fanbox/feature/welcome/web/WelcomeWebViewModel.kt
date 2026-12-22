package me.matsumo.fanbox.feature.welcome.web

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.category.WelcomeLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.LoginState
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.repository.cookie.toFanboxCookieRecords
import me.matsumo.fanbox.core.repository.pop.PopProbeResult
import me.matsumo.fanbox.core.repository.pop.classifyPopAttemptForFallback
import me.matsumo.fanbox.core.repository.pop.probeErrorCode
import me.matsumo.fanbox.core.repository.pop.probeStepsLabel
import me.matsumo.fanbox.feature.welcome.LoginCheckTrigger
import me.matsumo.fanbox.feature.welcome.login.LoginAttempt
import me.matsumo.fanbox.feature.welcome.sendLoginChecked
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import kotlin.time.TimeSource
import com.multiplatform.webview.cookie.Cookie as WebViewCookie

class WelcomeWebViewModel(private val fanboxRepository: FanboxRepository, private val settingRepository: SettingRepository) : ViewModel() {

    private var attempt: LoginAttempt? = null

    fun startAttempt(forced: Boolean) {
        if (attempt == null) attempt = LoginAttempt("web", forced)
    }

    fun saved() {
        attempt?.finish("success")
    }

    override fun onCleared() {
        attempt?.finish("cancelled")
    }

    /**
     * Cookie を保存する。保存できた場合だけ true を返す。
     *
     * 保存先が資格情報を受け取れない場合、保存は例外になる。呼び出し元がログイン失敗として
     * 扱えるよう、例外を投げずに戻り値で伝える。
     */
    @OptIn(ExperimentalTime::class)
    suspend fun saveCookies(cookies: List<WebViewCookie>): Boolean = suspendRunCatching {
        fanboxRepository.setCookies(cookies.toFanboxCookieRecords(Clock.System.now().toEpochMilliseconds()))
    }.isSuccess

    /**
     * Cookie を保存し、そのセッションでログインできているかを確かめる。
     *
     * FANBOX がセッションを無効と答えた場合は、保存した Cookie を消す。消さないと、無効なセッションが
     * 次回起動時に使われる。確かめられなかっただけの場合は残す。通信の失敗やメンテナンスのたびに、
     * 有効かもしれないセッションを捨てないため。
     *
     * 確かめた結果は [trigger] とともに記録する。
     */
    internal suspend fun checkSessionId(cookies: List<WebViewCookie>, trigger: LoginCheckTrigger): LoginState {
        val loginState = saveAndCheckSession(cookies)

        loginState.sendLoginChecked(trigger)

        return loginState
    }

    private suspend fun saveAndCheckSession(cookies: List<WebViewCookie>): LoginState {
        if (!saveCookies(cookies)) return LoginState.LoggedOut

        val loginState = fanboxRepository.checkLoginState()
        val isSessionRejected = loginState == LoginState.LoggedOut || loginState == LoginState.SessionUnreadable

        if (isSessionRejected) saveCookies(emptyList())

        return loginState
    }

    suspend fun isForcePopLoginPending(): Boolean = suspendRunCatching {
        fanboxRepository.isForcePopLoginPending()
    }.getOrDefault(false)

    suspend fun hasPopKey(): Boolean = fanboxRepository.hasPopKey()

    /** ログイン完了時の PoP 関連状態を保存する。画面を閉じる前に保存を終えるため、完了まで待つ。 */
    suspend fun onLoginCompleted(
        isForcedPop: Boolean,
        isWebPopSucceeded: Boolean,
    ) {
        withContext(NonCancellable) {
            suspendRunCatching {
                fanboxRepository.onLoginCompleted(
                    isForcedPop = isForcedPop,
                    isWebPopSucceeded = isWebPopSucceeded,
                )
            }
        }
    }

    /**
     * アプリ側の PoP 手続きを試して結果をログに記録し、フォールバック判定区分を返す。
     *
     * `performPop` が例外を投げた場合もログインを止めないよう [PopProbeResult.Indeterminate] を返し、
     * キャンセルだけはそのまま呼び出し元へ伝える。
     */
    suspend fun probePopAfterLogin(): PopProbeResult {
        val startedAt = TimeSource.Monotonic.markNow()
        val attempt = suspendRunCatching {
            fanboxRepository.performPop(
                endpoint = "login",
                timeout = 10.seconds,
            )
        }.getOrNull()

        if (attempt == null) {
            WelcomeLog.loginPopProbe(
                result = PopProbeResult.Indeterminate.label,
                steps = "none",
                errorCode = "none",
                keyState = "unknown",
                failure = "exception",
                elapsedMs = startedAt.elapsedNow().inWholeMilliseconds,
            ).send()
            return PopProbeResult.Indeterminate
        }

        val result = classifyPopAttemptForFallback(attempt)

        WelcomeLog.loginPopProbe(
            result = result.label,
            steps = attempt.probeStepsLabel(),
            errorCode = attempt.probeErrorCode(),
            keyState = attempt.keyState.name.lowercase(),
            failure = attempt.failure?.name?.lowercase() ?: "none",
            elapsedMs = startedAt.elapsedNow().inWholeMilliseconds,
        ).send()

        return result
    }

    fun debugLogin() {
        viewModelScope.launch {
            fanboxRepository.libraryAccount.bind(null)
            settingRepository.setTestUser(true)
            settingRepository.setFollowTabDefaultHome(
                isFollowTabDefaultHome = true,
                isDefault = true,
            )
        }
    }
}
