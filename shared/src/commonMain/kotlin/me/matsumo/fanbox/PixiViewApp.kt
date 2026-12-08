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
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.icerock.moko.biometry.compose.BindBiometryAuthenticatorEffect
import dev.icerock.moko.biometry.compose.rememberBiometryAuthenticatorFactory
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.matsumo.fanbox.components.PixiViewScreen
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.model.GuestSource
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.ThemeConfig
import me.matsumo.fanbox.core.repository.pop.PopFallbackController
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
import me.matsumo.fanbox.core.ui.theme.DarkDefaultColorScheme
import me.matsumo.fanbox.core.ui.theme.LightDefaultColorScheme
import me.matsumo.fanbox.core.ui.theme.PixiViewTheme
import me.matsumo.fanbox.core.ui.view.LoadingView
import me.matsumo.fanbox.core.ui.view.NativeView
import me.matsumo.fanbox.pop.PixiViewPopFallbackSheet
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun PixiViewApp(
    windowSize: WindowWidthSizeClass,
    nativeViews: ImmutableMap<String, () -> NativeView?>,
    modifier: Modifier = Modifier,
    isAdsSdkInitialized: Boolean = true,
    viewModel: PixiViewViewModel = koinViewModel(),
    navigatorExtension: NavigatorExtension = koinInject(),
    pixiViewConfig: PixiViewConfig = koinInject(),
    popFallbackController: PopFallbackController = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val guestSource by viewModel.guestSource.collectAsStateWithLifecycle()
    val activePopFallbackRequest by popFallbackController.activeRequest.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val shouldUseDarkTheme = shouldUseDarkTheme(screenState)

    val biometryAuthenticatorFactory = rememberBiometryAuthenticatorFactory()
    val biometryAuthenticator = biometryAuthenticatorFactory.createBiometryAuthenticator()

    val navigationType = when (windowSize) {
        WindowWidthSizeClass.Medium -> PixiViewNavigationType.NavigationRail
        WindowWidthSizeClass.Expanded -> PixiViewNavigationType.PermanentNavigationDrawer
        else -> PixiViewNavigationType.BottomNavigation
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
                    PixiViewScreen(
                        modifier = Modifier.fillMaxSize(),
                        uiState = uiState,
                        onRequestInitPixiViewId = viewModel::initPixiViewId,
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

                    if (uiState.isAppLocked) {
                        scope.launch {
                            if (currentPlatform == Platform.Android) {
                                // Wait for the bind fragment manager.
                                delay(1000.milliseconds)
                            }

                            if (viewModel.tryToAuthenticate(biometryAuthenticator)) {
                                viewModel.setAppLock(false)
                            } else {
                                navigatorExtension.killApp()
                            }
                        }
                    }

                    activePopFallbackRequest?.takeIf { !uiState.isAppLocked }?.let { request ->
                        PixiViewPopFallbackSheet(request)
                    }
                }
            }

            DisposableEffect(lifecycleOwner, popFallbackController) {
                val observer = object : DefaultLifecycleObserver {
                    override fun onCreate(owner: LifecycleOwner) {
                        // viewModel.billingClientInitialize()
                    }

                    override fun onResume(owner: LifecycleOwner) {
                        popFallbackController.setUiHostForeground(true)
                        viewModel.setAppLock(true)
                        viewModel.billingClientUpdate()
                    }

                    override fun onPause(owner: LifecycleOwner) {
                        popFallbackController.setUiHostForeground(false)
                    }

                    override fun onDestroy(owner: LifecycleOwner) {
                        // viewModel.billingClientFinish()
                    }
                }

                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    popFallbackController.onUiHostDisposed()
                }
            }
        }
    }
}

private fun Setting.shouldLoadInterstitialAd(): Boolean = !hasPrivilege && shouldShowInterstitialAd

private suspend fun handlePostDetailClosedForInterstitialAd(viewModel: PixiViewViewModel, interstitialAdState: InterstitialAdState) {
    // iOS はインタースティシャル広告が未実装のため、表示を試みず、計測もしない
    if (currentPlatform != Platform.Android) return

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
