package me.matsumo.fanbox

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.icerock.moko.biometry.BiometryAuthenticator
import dev.icerock.moko.resources.desc.desc
import io.github.aakira.napier.Napier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.billing.BillingClient
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.category.AdsLog
import me.matsumo.fanbox.core.logs.category.BillingLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.DownloadState
import me.matsumo.fanbox.core.model.GuestSource
import me.matsumo.fanbox.core.model.LoginState
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.fanbox.MetaData
import me.matsumo.fanbox.core.model.updatedBy
import me.matsumo.fanbox.core.repository.DownloadPostsRepository
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.LaunchLogRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.error_no_data
import me.matsumo.fanbox.core.resources.home_app_lock_message
import me.matsumo.fanbox.core.resources.home_app_lock_title
import me.matsumo.fanbox.core.ui.ads.InterstitialAdShowResult
import me.matsumo.fanbox.core.ui.ads.shouldShowPostDetailInterstitialAd
import me.matsumo.fanbox.core.ui.extensition.Platform
import me.matsumo.fanbox.core.ui.extensition.currentPlatform
import me.matsumo.fanbox.core.ui.extensition.getFanboxMetadataDummy
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

class PixiViewViewModel(
    private val settingRepository: SettingRepository,
    private val fanboxRepository: FanboxRepository,
    downloadPostsRepository: DownloadPostsRepository,
    launchLogRepository: LaunchLogRepository,
    private val billingClient: BillingClient,
    private val pixiViewConfig: PixiViewConfig,
) : ViewModel() {

    private val loginStateFlow: MutableSharedFlow<LoginState> = MutableSharedFlow(replay = 1)
    private val isAppLockedFlow: MutableStateFlow<Boolean> = MutableStateFlow(true)
    private val metadataFlow: MutableStateFlow<MetaData> = MutableStateFlow(getFanboxMetadataDummy())
    private val isBillingSyncSucceededFlow: MutableStateFlow<Boolean> = MutableStateFlow(false)

    // インタースティシャル広告の頻度判定用。永続化せずプロセス内のみ保持する
    private var interstitialPostCloseCount = 0
    private var lastInterstitialShownEpochSeconds = 0L

    // 前回の試行で表示できなかったか。true のあいだは、クローズ回数によらず次のクローズで再試行する
    private var isInterstitialShowRetryPending = false

    val screenState = combine(
        listOf(
            settingRepository.setting,
            fanboxRepository.sessionId,
            downloadPostsRepository.downloadState,
            metadataFlow,
            loginStateFlow,
            isAppLockedFlow,
            isBillingSyncSucceededFlow,
        ),
    ) { flows ->
        val setting = flows[0] as Setting
        val sessionId = flows[1] as String?
        val downloadState = flows[2] as DownloadState
        val fanboxMetadata = flows[3] as MetaData
        val loginState = flows[4] as LoginState
        val isAppLocked = flows[5] as Boolean
        val isBillingSyncSucceeded = flows[6] as Boolean

        ScreenState.Idle(
            MainUiState(
                setting = setting,
                sessionId = sessionId.orEmpty(),
                fanboxMetadata = fanboxMetadata,
                downloadState = downloadState,
                loginState = loginState,
                isAppLocked = isAppLocked && (currentPlatform != Platform.Android || setting.isUseAppLock),
                isBillingSyncSucceeded = isBillingSyncSucceeded,
            ),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(stopTimeout = 5.seconds),
        initialValue = ScreenState.Loading,
    )

    /** 起動中の読み込み画面で、guest のロードを待っていることを示すために使う。 */
    val guestSource: StateFlow<GuestSource> = fanboxRepository.guestSource

    private val reviews = ReviewRequests()
    val reviewRequest = reviews.requests

    init {
        launchLogRepository.launch()

        viewModelScope.launch {
            reviews.observe(
                reservations = downloadPostsRepository.reservingPosts,
                launchCount = launchLogRepository::getLaunchCount,
            )
        }

        viewModelScope.launch {
            fanboxRepository.logoutTrigger.collectLatest {
                markLoggedOut()
            }
        }

        viewModelScope.launch {
            fanboxRepository.sessionInvalidatedTrigger.collectLatest {
                markLoggedOut()
            }
        }

        viewModelScope.launch {
            settingRepository.setting.collectLatest {
                LogConfigurator.configure(
                    pixiViewConfig = pixiViewConfig,
                    setting = it,
                )
            }
        }

        viewModelScope.launch {
            while (isActive) {
                updateState()
                delay(10.minutes)
            }
        }
    }

    fun billingClientUpdate() {
        viewModelScope.launch {
            isBillingSyncSucceededFlow.emit(false)

            delay(3000.milliseconds)

            suspendRunCatching { billingClient.getPlusStatus() }.onSuccess { plusStatus ->
                settingRepository.setPlusStatus(plusStatus)
                isBillingSyncSucceededFlow.emit(true)
            }
        }
    }

    @OptIn(ExperimentalTime::class)
    fun recordBillingRetentionPromptShown() {
        viewModelScope.launch {
            val setting = settingRepository.setting.first()
            val shownAtMillis = Clock.System.now().toEpochMilliseconds()

            settingRepository.recordBillingRetentionPromptShown(
                shownAtMillis = shownAtMillis,
                unsubscribeDetectedAtMillis = setting.plusUnsubscribeDetectedAtMillis,
            )

            BillingLog.retentionPromptShown(
                planType = setting.plusPlanType.name,
                unsubscribeDetectedAtMillis = setting.plusUnsubscribeDetectedAtMillis,
                isAnnualOfferShown = setting.shouldShowBillingRetentionAnnualOffer,
            ).send()
        }
    }

    @OptIn(ExperimentalUuidApi::class, ExperimentalTime::class)
    fun initPixiViewId() {
        viewModelScope.launch {
            settingRepository.setPixiViewId(Uuid.random().toString())
        }
    }

    @OptIn(ExperimentalTime::class)
    fun initFirstLaunchTime() {
        viewModelScope.launch {
            settingRepository.setFirstLaunchTime(Clock.System.now().epochSeconds)
        }
    }

    /**
     * ログインしているかを確かめ直す。
     *
     * 起動直後は確かめた結果をそのまま使う。ログイン中に確かめられなかっただけなら、ログイン中のままにする。
     */
    fun updateState() {
        viewModelScope.launch { applyLoginState(checkLoginState()) }
    }

    /** 保存したセッションを捨ててログイン画面へ戻る。ブックマークとブロックの設定は残す。 */
    fun relogin() {
        viewModelScope.launch {
            suspendRunCatching { fanboxRepository.clearSession() }.onFailure { failure ->
                Napier.w(failure) { "Failed to clear the session before logging in again." }
            }

            markLoggedOut()
        }
    }

    private suspend fun markLoggedOut() {
        fanboxRepository.libraryAccount.bind(null)
        onNotificationLogout()
        loginStateFlow.emit(LoginState.LoggedOut)
    }

    private suspend fun applyLoginState(checkedState: LoginState) {
        val currentState = loginStateFlow.replayCache.firstOrNull()
        val nextState = currentState?.updatedBy(checkedState) ?: checkedState

        Napier.d { "update home state. loginState: ${nextState::class.simpleName}" }

        val previousUser = (currentState as? LoginState.LoggedIn)?.metaData?.context?.user?.userId
        val nextUser = (nextState as? LoginState.LoggedIn)?.metaData?.context?.user?.userId
        val switched = previousUser != null && nextUser != null && previousUser != nextUser

        val loggedOut = currentState is LoginState.LoggedIn && nextState is LoginState.LoggedOut

        if (switched || loggedOut) {
            onNotificationLogout()
        }

        when (checkedState) {
            is LoginState.LoggedIn -> fanboxRepository.libraryAccount.bind(nextUser)
            LoginState.LoggedOut -> fanboxRepository.libraryAccount.bind(null)
            else -> Unit
        }

        if (nextState is LoginState.LoggedIn) metadataFlow.value = nextState.metaData

        loginStateFlow.emit(nextState)
    }

    private suspend fun checkLoginState(): LoginState {
        if (settingRepository.setting.first().isTestUser) return LoginState.LoggedIn(getFanboxMetadataDummy())

        importOldSessionId()

        return fanboxRepository.checkLoginState()
    }

    /**
     * Room 導入より前の保存先に残っているセッションを、現在の保存先へ取り込む。
     *
     * 読み出しから取り込み元の削除までは保存先の側で直列化する。取り込みの途中で
     * ログアウトが挟まると、消えたはずのセッションを取り込んで復活させるため。
     */
    private suspend fun importOldSessionId() {
        val isImported = suspendRunCatching { fanboxRepository.importPreRoomSession() }.getOrDefault(false)

        if (!isImported) {
            Napier.w { "Failed to import the legacy session; keeping the old source for a later retry." }
        }
    }

    internal suspend fun usesAppLock(): Boolean = settingRepository.loadAppLock()

    internal fun updateLock(locked: Boolean) {
        isAppLockedFlow.value = locked
    }

    fun setAppLock(isAppLock: Boolean) {
        viewModelScope.launch {
            isAppLockedFlow.emit(if (settingRepository.setting.first().isUseAppLock) isAppLock else false)
        }
    }

    @OptIn(ExperimentalTime::class)
    suspend fun onPostDetailClosedForInterstitialAd(showInterstitialAd: suspend () -> InterstitialAdShowResult) {
        val setting = settingRepository.setting.first()
        if (!setting.canHandlePostDetailInterstitialAd()) return

        val currentEpochSeconds = Clock.System.now().epochSeconds
        val isRetry = isInterstitialShowRetryPending
        interstitialPostCloseCount += 1

        val canShowInterstitialAd = shouldShowPostDetailInterstitialAd(
            postCloseCount = interstitialPostCloseCount,
            currentEpochSeconds = currentEpochSeconds,
            lastShownEpochSeconds = lastInterstitialShownEpochSeconds,
            isRetryPending = isRetry,
        )
        if (!canShowInterstitialAd) return

        val showResult = showInterstitialAd()
        val wasShown = showResult == InterstitialAdShowResult.Shown

        AdsLog.interstitialShowAttempted(showResult.logValue, isRetry).send()

        isInterstitialShowRetryPending = !wasShown

        if (wasShown) {
            interstitialPostCloseCount = 0
            lastInterstitialShownEpochSeconds = currentEpochSeconds
        }
    }

    suspend fun tryToAuthenticate(biometryAuthenticator: BiometryAuthenticator): Boolean = suspendRunCatching {
        biometryAuthenticator.checkBiometryAuthentication(
            requestTitle = getString(Res.string.home_app_lock_title).desc(),
            requestReason = getString(Res.string.home_app_lock_message).desc(),
            failureButtonText = getString(Res.string.error_no_data).desc(),
            allowDeviceCredentials = true,
        )
    }.fold(
        onSuccess = { it },
        onFailure = { false },
    )
}

private fun Setting.canHandlePostDetailInterstitialAd(): Boolean = !hasPrivilege && shouldShowInterstitialAd

/** アプリ全体の表示状態をまとめた UI モデル。 */
@Stable
data class MainUiState(
    val setting: Setting,
    val sessionId: String,
    val fanboxMetadata: MetaData,
    val downloadState: DownloadState,
    val loginState: LoginState,
    val isAppLocked: Boolean,
    val isBillingSyncSucceeded: Boolean,
)
