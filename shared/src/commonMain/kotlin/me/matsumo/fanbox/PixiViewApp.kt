package me.matsumo.fanbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.icerock.moko.biometry.compose.BindBiometryAuthenticatorEffect
import dev.icerock.moko.biometry.compose.rememberBiometryAuthenticatorFactory
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.matsumo.fanbox.components.PixiViewScreen
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.logs.logger.startApplicationLogging
import me.matsumo.fanbox.core.model.GuestSource
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.ThemeConfig
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.guest_updating
import me.matsumo.fanbox.core.ui.AsyncLoadContents
import me.matsumo.fanbox.core.ui.ads.InterstitialAdState
import me.matsumo.fanbox.core.ui.ads.rememberInterstitialAdState
import me.matsumo.fanbox.core.ui.component.PixiViewBackground
import me.matsumo.fanbox.core.ui.extensition.LocalNavigationType
import me.matsumo.fanbox.core.ui.extensition.NavigationType
import me.matsumo.fanbox.core.ui.extensition.NavigatorExtension
import me.matsumo.fanbox.core.ui.extensition.PixiViewNavigationType
import me.matsumo.fanbox.core.ui.extensition.Platform
import me.matsumo.fanbox.core.ui.extensition.currentPlatform
import me.matsumo.fanbox.core.ui.navigation.LocalUnlocked
import me.matsumo.fanbox.core.ui.theme.DarkDefaultColorScheme
import me.matsumo.fanbox.core.ui.theme.LightDefaultColorScheme
import me.matsumo.fanbox.core.ui.theme.PixiViewTheme
import me.matsumo.fanbox.core.ui.view.LoadingView
import me.matsumo.fanbox.core.ui.view.NativeView
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun PixiViewApp(
    windowSize: WindowWidthSizeClass,
    onRequestReview: suspend () -> Unit,
    nativeViews: ImmutableMap<String, () -> NativeView?>,
    modifier: Modifier = Modifier,
    isAdsSdkInitialized: Boolean = true,
    viewModel: PixiViewViewModel = koinViewModel(),
    navigatorExtension: NavigatorExtension = koinInject(),
    pixiViewConfig: PixiViewConfig = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val guestSource by viewModel.guestSource.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val shouldUseDarkTheme = shouldUseDarkTheme(screenState)

    val biometryAuthenticatorFactory = rememberBiometryAuthenticatorFactory()
    val biometryAuthenticator = biometryAuthenticatorFactory.createBiometryAuthenticator()

    val navigationType = when (windowSize) {
        WindowWidthSizeClass.Medium -> PixiViewNavigationType.NavigationRail
        WindowWidthSizeClass.Expanded -> PixiViewNavigationType.PermanentNavigationDrawer
        else -> PixiViewNavigationType.BottomNavigation
    }

    val requestReview by rememberUpdatedState(onRequestReview)

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.reviewRequest.collect { requestReview() }
        }
    }

    if (currentPlatform != Platform.Android) {
        LifecycleStartEffect(Unit) {
            val stopLogging = scope.startApplicationLogging()

            onStopOrDispose { stopLogging() }
        }
    }

    BindBiometryAuthenticatorEffect(biometryAuthenticator)

    CompositionLocalProvider(LocalNavigationType provides NavigationType(navigationType)) {
        AsyncLoadContents(
            modifier = modifier.fillMaxSize(),
            screenState = screenState,
            containerColor = if (shouldUseDarkTheme) DarkDefaultColorScheme.surface else LightDefaultColorScheme.surface,
            loadingMessage = if (guestSource == GuestSource.Loading) stringResource(Res.string.guest_updating) else null,
            loadingMessageColor = if (shouldUseDarkTheme) DarkDefaultColorScheme.onSurfaceVariant else LightDefaultColorScheme.onSurfaceVariant,
        ) { uiState ->
            // Mobile Ads SDK の初期化前にロードすると、メディエーションの各アダプタが参加できないため、初期化を待つ
            val shouldLoadInterstitialAd = uiState.setting.shouldLoadInterstitialAd() && isAdsSdkInitialized
            val interstitialAdState = rememberInterstitialAdState(
                adUnitId = pixiViewConfig.interstitialAdUnitId,
                enable = shouldLoadInterstitialAd,
            )

            SideEffect(shouldLoadInterstitialAd, interstitialAdState) {
                if (shouldLoadInterstitialAd) {
                    interstitialAdState.load()
                }
            }

            PixiViewTheme(
                sessionId = uiState.sessionId,
                fanboxMetadata = uiState.fanboxMetadata,
                themeConfig = uiState.setting.themeConfig,
                themeColorConfig = uiState.setting.themeColorConfig,
                pixiViewConfig = pixiViewConfig,
                isAdsSdkInitialized = isAdsSdkInitialized,
                nativeViews = nativeViews,
            ) {
                PixiViewBackground(Modifier) {
                    CompositionLocalProvider(LocalUnlocked provides !uiState.isAppLocked) {
                        PixiViewScreen(
                            modifier = Modifier.fillMaxSize(),
                            uiState = uiState,
                            onRequestFirstLaunchFlag = viewModel::initFirstLaunchTime,
                            onRequestUpdateState = viewModel::updateState,
                            onRequestRelogin = viewModel::relogin,
                            onBillingRetentionPromptShow = viewModel::recordBillingRetentionPromptShown,
                            onPostDetailClose = {
                                handlePostDetailClosedForInterstitialAd(
                                    viewModel = viewModel,
                                    interstitialAdState = interstitialAdState,
                                )
                            },
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.isAppLocked,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        LoadingView(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surface),
                        )
                    }

                    // iOS は復帰ごとの認証結果で通知の遷移を制御する。Android は FragmentManager の接続を待つ。
                    if (currentPlatform != Platform.Android) {
                        ObserveIosAppLock(
                            enabled = uiState.setting.isUseAppLock,
                            usesLock = viewModel::usesAppLock,
                            updateLock = viewModel::updateLock,
                            authenticate = { viewModel.tryToAuthenticate(biometryAuthenticator) },
                            onFailure = { navigatorExtension.killApp() },
                        )
                    } else if (uiState.isAppLocked) {
                        scope.launch {
                            // FragmentManager が接続されるまで待つ。
                            delay(1000.milliseconds)

                            if (viewModel.tryToAuthenticate(biometryAuthenticator)) {
                                viewModel.setAppLock(false)
                            } else {
                                navigatorExtension.killApp()
                            }
                        }
                    }
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = object : DefaultLifecycleObserver {
                    override fun onCreate(owner: LifecycleOwner) {
                        // viewModel.billingClientInitialize()
                    }

                    override fun onResume(owner: LifecycleOwner) {
                        if (currentPlatform == Platform.Android) viewModel.setAppLock(true)
                        viewModel.billingClientUpdate()
                    }

                    override fun onDestroy(owner: LifecycleOwner) {
                        // viewModel.billingClientFinish()
                    }
                }

                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
        }
    }
}

private fun Setting.shouldLoadInterstitialAd(): Boolean = !hasPrivilege && shouldShowInterstitialAd

private suspend fun handlePostDetailClosedForInterstitialAd(viewModel: PixiViewViewModel, interstitialAdState: InterstitialAdState) {
    // 表示後の再ロードは InterstitialAdState が広告を閉じたときに行う
    viewModel.onPostDetailClosedForInterstitialAd(interstitialAdState::show)
}

@ReadOnlyComposable
@Composable
private fun shouldUseDarkTheme(screenState: ScreenState<MainUiState>): Boolean {
    val default = isSystemInDarkTheme()
    val data = (screenState as? ScreenState.Idle)?.data ?: return default

    return when (data.setting.themeConfig) {
        ThemeConfig.Light -> false
        ThemeConfig.Dark -> true
        ThemeConfig.System -> default
    }
}

internal expect fun onNotificationLogout()
