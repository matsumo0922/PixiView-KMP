package me.matsumo.fanbox.feature.welcome.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.model.LoginState
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.welcome_login_toast_failed
import me.matsumo.fanbox.feature.welcome.LoginCheckTrigger
import me.matsumo.fanbox.feature.welcome.loginFailureMessage
import me.matsumo.fanbox.feature.welcome.sendLoginChecked
import org.jetbrains.compose.resources.StringResource

class WelcomeLoginViewModel(private val settingRepository: SettingRepository, private val fanboxRepository: FanboxRepository) : ViewModel() {

    private val _screenState = MutableStateFlow<ScreenState<Boolean>>(ScreenState.Loading)
    private val _triggerLoginError = Channel<StringResource>(Channel.BUFFERED)

    val screenState = _screenState.asStateFlow()
    val triggerLoginError = _triggerLoginError.receiveAsFlow()

    fun fetchLoggedIn() {
        viewModelScope.launch { checkLoggedIn(null) }
    }

    /**
     * セッションを保存し、ログイン状態を取り直す。
     *
     * 保存先が資格情報を受け取れない場合、保存は例外になる。取りこぼすと失敗が画面に出ないため、
     * 受け止めてログイン失敗として扱う。ログインできなかった場合は、その理由を伝える。
     */
    fun setSessionId(sessionId: String) {
        viewModelScope.launch {
            val forced = suspendRunCatching { fanboxRepository.isForcePopLoginPending() }.getOrDefault(false)
            val attempt = LoginAttempt("session_id", forced)
            val isSaved = suspendRunCatching { fanboxRepository.setSessionId(sessionId) }.isSuccess
            if (!isSaved) attempt.finish("save_failed")

            val failureMessage = if (isSaved) checkLoggedIn(LoginCheckTrigger.Input, attempt) else Res.string.welcome_login_toast_failed
            if (failureMessage == null) completeForcePopLogin()

            if (failureMessage != null) {
                _screenState.value = ScreenState.Idle(false)
                _triggerLoginError.send(failureMessage)
            }
        }
    }

    /**
     * 手入力のセッションでログインした場合も、強制 pop の目印を消してループ防止の状態を保存する。
     * 強制 pop でログイン画面へ来た利用者が手入力で戻った場合に、同じ拒否で再ログインを繰り返さないようにするため。
     */
    private suspend fun completeForcePopLogin() = withContext(NonCancellable) {
        // ログインの確認が通った後に呼ぶ。失敗した入力では目印を残し、正しい入力や Web ログインで強制 pop を続けられるようにする
        suspendRunCatching {
            val isForcedPop = fanboxRepository.isForcePopLoginPending()
            fanboxRepository.onLoginCompleted(
                isForcedPop = isForcedPop,
                isWebPopSucceeded = false,
            )
        }
    }

    /** 保存したセッションを捨てる。ブックマークとブロックの設定は残す。 */
    fun clearSession() {
        viewModelScope.launch {
            suspendRunCatching {
                fanboxRepository.clearSession()
            }
        }
    }

    /**
     * ログインしているかを確かめて画面へ反映する。ログインしていない場合は、利用者へ見せる理由を返す。
     *
     * テスト用のユーザーは確かめずにログイン中とみなす。[trigger] がある場合は、確かめた結果を記録する。
     * 画面を開いたときの確認は利用者のログイン操作ではないため、記録しない。
     */
    private suspend fun checkLoggedIn(
        trigger: LoginCheckTrigger?,
        attempt: LoginAttempt? = null,
    ): StringResource? {
        _screenState.value = ScreenState.Loading

        if (settingRepository.setting.first().isTestUser) {
            attempt?.finish("success")
            _screenState.value = ScreenState.Idle(true)
            return null
        }

        val loginState = fanboxRepository.checkLoginState()
        val isLoggedIn = loginState is LoginState.LoggedIn

        val result = when (loginState) {
            is LoginState.LoggedIn -> "success"
            LoginState.LoggedOut -> "rejected"
            LoginState.SessionUnreadable -> "session_unreadable"
            is LoginState.Unverified -> "unverified"
        }

        attempt?.finish(result)
        trigger?.let { loginState.sendLoginChecked(it) }

        if (isLoggedIn) setDefaultHomeTab()

        _screenState.value = ScreenState.Idle(isLoggedIn)

        return if (isLoggedIn) null else loginState.loginFailureMessage()
    }

    private suspend fun setDefaultHomeTab() {
        suspendRunCatching {
            fanboxRepository.getSupportedPosts(null, 10)
        }.fold(
            onSuccess = { it.contents.isEmpty() },
            onFailure = { true },
        ).also {
            settingRepository.setFollowTabDefaultHome(
                isFollowTabDefaultHome = it,
                isDefault = true,
            )
        }
    }
}
