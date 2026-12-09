package me.matsumo.fanbox.core.ui.pop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.multiplatform.webview.cookie.CookieManager
import com.multiplatform.webview.web.LoadingState
import com.multiplatform.webview.web.WebView
import com.multiplatform.webview.web.WebViewState
import com.multiplatform.webview.web.rememberWebViewNavigator
import com.multiplatform.webview.web.rememberWebViewState
import io.github.aakira.napier.Napier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.repository.cookie.FANBOX_SESSION_COOKIE_NAME
import me.matsumo.fanbox.core.repository.cookie.FANBOX_WEBVIEW_USER_AGENT
import me.matsumo.fanbox.core.repository.cookie.toFanboxCookieRecords
import me.matsumo.fanbox.core.repository.pop.PopFallbackOutcome
import me.matsumo.fanbox.core.repository.pop.PopFallbackReport
import me.matsumo.fanbox.core.repository.pop.PopFallbackSheetResult
import me.matsumo.fanbox.core.repository.pop.PopFallbackStep
import me.matsumo.fanbox.core.repository.pop.PopIndexedDbState
import me.matsumo.fanbox.core.repository.pop.PopWebViewNavigationState
import me.matsumo.fanbox.core.repository.pop.evaluatePopWebViewPath
import me.matsumo.fanbox.core.repository.pop.evaluatePopWebViewUrl
import me.matsumo.fanbox.core.repository.pop.isFanboxPopUrl
import me.matsumo.fanbox.core.repository.pop.popFallbackUrlOf
import me.matsumo.fanbox.core.repository.pop.sanitizePopLastPath
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.pop_verification_login_notice
import me.matsumo.fanbox.core.resources.pop_verification_title
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

/**
 * FANBOX の `/pop` ページを開くモーダルボトムシート。
 *
 * 既存のアプリ Cookie を WebView へ渡してから `/pop` を開き、戻り先（`/creators/find`）へ移ったら
 * WebView の Cookie を回収して [onComplete] へ返す。ログイン画面へ遷移した場合はシートを閉じず、
 * 再ログイン後に戻り先へ到達したら回収する。想定外ページ・読み込み失敗・手動の終了は失敗として返す。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PopFallbackSheet(
    requiredError: FanboxPopError,
    initialCookies: ImmutableList<FanboxCookieRecord>,
    onComplete: (PopFallbackSheetResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val startedAt = remember(requiredError) { TimeSource.Monotonic.markNow() }
    val observedSteps = remember(requiredError) { mutableStateListOf<PopFallbackStep>() }
    var popDbState by remember(requiredError) { mutableStateOf(PopIndexedDbState.Unknown) }
    var lastObservedUrl by remember(requiredError) { mutableStateOf<String?>(null) }
    var navigationState by remember(requiredError) { mutableStateOf(PopWebViewNavigationState()) }
    var seedResult by remember(requiredError) { mutableStateOf(PopWebViewCookieSeedResult()) }
    var isCookiesSeeded by remember(requiredError) { mutableStateOf(false) }
    var isCompleted by remember(requiredError) { mutableStateOf(false) }

    fun finish(
        outcome: PopFallbackOutcome,
        cookies: List<FanboxCookieRecord> = emptyList(),
    ) {
        if (isCompleted) return
        isCompleted = true

        val report = buildFallbackReport(
            outcome = outcome,
            popDb = popDbState,
            steps = observedSteps.toList(),
            lastUrl = lastObservedUrl,
            startedAt = startedAt,
            initialCookies = initialCookies,
            seedResult = seedResult,
            viaLogin = navigationState.hasVisitedLogin,
        )

        onComplete(PopFallbackSheetResult(report = report, cookies = cookies))
    }

    fun finishWithOutcome(
        outcome: PopFallbackOutcome,
        cookieManager: CookieManager,
    ) {
        scope.launch {
            val cookies = if (outcome == PopFallbackOutcome.Returned) collectFanboxCookies(cookieManager) else emptyList()
            finish(outcome = outcome, cookies = cookies)
        }
    }

    fun applyNavigationState(
        nextState: PopWebViewNavigationState,
        cookieManager: CookieManager,
    ) {
        navigationState = nextState
        nextState.outcome?.let { outcome -> finishWithOutcome(outcome, cookieManager) }
    }

    LaunchedEffect(requiredError, initialCookies) {
        seedResult = preparePopWebViewCookies(
            cookies = initialCookies,
            nowEpochMilliseconds = Clock.System.now().toEpochMilliseconds(),
        )
        isCookiesSeeded = true
    }

    ModalBottomSheet(
        modifier = modifier,
        onDismissRequest = { finish(PopFallbackOutcome.Closed) },
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .imePadding(),
        ) {
            PopFallbackSheetHeader(
                modifier = Modifier.fillMaxWidth(),
                onCloseClick = { finish(PopFallbackOutcome.Closed) },
            )

            HorizontalDivider()

            if (navigationState.isOnLoginFlow) {
                PopFallbackLoginNotice(
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCookiesSeeded) {
                PopFallbackWebViewBody(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    initialUrl = popFallbackUrlOf(requiredError),
                    onUrlChange = { url, cookieManager ->
                        lastObservedUrl = url
                        applyNavigationState(
                            nextState = evaluatePopWebViewUrl(url, navigationState),
                            cookieManager = cookieManager,
                        )
                    },
                    onObserverEvent = { event, cookieManager ->
                        when (event) {
                            is PopObserverEvent.Step -> observedSteps.add(event.step)

                            is PopObserverEvent.PopDb -> popDbState = event.state

                            is PopObserverEvent.Location -> {
                                lastObservedUrl = "$POP_OBSERVER_ORIGIN${event.path}"
                                applyNavigationState(
                                    nextState = evaluatePopWebViewPath(event.path, navigationState),
                                    cookieManager = cookieManager,
                                )
                            }
                        }
                    },
                    onLoadError = { cookieManager ->
                        finishWithOutcome(PopFallbackOutcome.LoadError, cookieManager)
                    },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun PopFallbackSheetHeader(
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.pop_verification_title),
            style = MaterialTheme.typography.titleMedium,
        )

        IconButton(onCloseClick) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun PopFallbackLoginNotice(
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            text = stringResource(Res.string.pop_verification_login_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun PopFallbackWebViewBody(
    initialUrl: String,
    onUrlChange: (String?, CookieManager) -> Unit,
    onObserverEvent: (PopObserverEvent, CookieManager) -> Unit,
    onLoadError: (CookieManager) -> Unit,
    modifier: Modifier = Modifier,
) {
    val webViewState = rememberWebViewState(initialUrl)
    val navigator = rememberWebViewNavigator()
    val currentOnUrlChange by rememberUpdatedState(onUrlChange)
    val currentOnObserverEvent by rememberUpdatedState(onObserverEvent)
    val currentOnLoadError by rememberUpdatedState(onLoadError)
    var observerHandle by remember { mutableStateOf<PopWebViewObserverHandle?>(null) }
    var hasCheckedPopDb by remember { mutableStateOf(false) }

    configurePopWebViewSettings(webViewState)

    LaunchedEffect(webViewState.lastLoadedUrl) {
        currentOnUrlChange(webViewState.lastLoadedUrl, webViewState.cookieManager)
    }

    LaunchedEffect(webViewState.loadingState, webViewState.lastLoadedUrl) {
        val isFinishedOnPop = webViewState.loadingState is LoadingState.Finished && isFanboxPopUrl(webViewState.lastLoadedUrl)
        if (!hasCheckedPopDb && isFinishedOnPop) {
            hasCheckedPopDb = true
            navigator.evaluateJavaScript(POP_INDEXED_DB_CHECK_SCRIPT)
        }
    }

    LaunchedEffect(webViewState.errorsForCurrentRequest.size) {
        val hasMainFrameError = webViewState.errorsForCurrentRequest.any { error -> error.isFromMainFrame }
        if (hasMainFrameError) {
            currentOnLoadError(webViewState.cookieManager)
        }
    }

    Box(modifier = modifier) {
        WebView(
            modifier = Modifier.fillMaxSize(),
            state = webViewState,
            navigator = navigator,
            onCreated = { nativeWebView ->
                observerHandle = attachPopWebViewObserver(
                    webView = nativeWebView,
                    onMessage = { raw ->
                        parsePopObserverMessage(raw)?.let { event ->
                            currentOnObserverEvent(event, webViewState.cookieManager)
                        }
                    },
                )
            },
            onDispose = {
                observerHandle?.detach()
                observerHandle = null
            },
        )

        (webViewState.loadingState as? LoadingState.Loading)?.also { loading ->
            LinearProgressIndicator(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
                progress = { loading.progress },
            )
        }
    }
}

private fun configurePopWebViewSettings(webViewState: WebViewState) {
    webViewState.webSettings.apply {
        isJavaScriptEnabled = true
        customUserAgentString = FANBOX_WEBVIEW_USER_AGENT

        androidWebSettings.apply {
            domStorageEnabled = true
            isJavaScriptEnabled = true
        }
    }
}

// 報告の組み立てに必要な観測値をまとめて渡すための private ヘルパー。
@Suppress("LongParameterList")
private fun buildFallbackReport(
    outcome: PopFallbackOutcome,
    popDb: PopIndexedDbState,
    steps: List<PopFallbackStep>,
    lastUrl: String?,
    startedAt: ComparableTimeMark,
    initialCookies: List<FanboxCookieRecord>,
    seedResult: PopWebViewCookieSeedResult,
    viaLogin: Boolean,
): PopFallbackReport = PopFallbackReport(
    outcome = outcome,
    popDb = popDb,
    steps = steps,
    lastPath = sanitizePopLastPath(lastUrl),
    elapsedSeconds = startedAt.elapsedNow().inWholeSeconds.toInt(),
    initialHasSessionId = initialCookies.any { record -> record.name == FANBOX_SESSION_COOKIE_NAME },
    initialCookieCount = initialCookies.size,
    seedFailedCount = seedResult.seedFailedCount,
    webViewSessionIdCount = seedResult.webViewSessionIdCount,
    viaLogin = viaLogin,
)

private suspend fun collectFanboxCookies(cookieManager: CookieManager): List<FanboxCookieRecord> = suspendRunCatching {
    withContext(Dispatchers.Main) {
        cookieManager.getCookies(POP_OBSERVER_ORIGIN)
    }.toFanboxCookieRecords(Clock.System.now().toEpochMilliseconds())
}.onFailure { failure ->
    Napier.w(failure) { "Failed to collect WebView cookies after PoP fallback." }
}.getOrDefault(emptyList())
