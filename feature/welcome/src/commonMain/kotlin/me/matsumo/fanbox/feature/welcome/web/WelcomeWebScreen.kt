package me.matsumo.fanbox.feature.welcome.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.multiplatform.webview.cookie.Cookie
import com.multiplatform.webview.cookie.WebViewCookieManager
import com.multiplatform.webview.request.RequestInterceptor
import com.multiplatform.webview.request.WebRequest
import com.multiplatform.webview.request.WebRequestInterceptResult
import com.multiplatform.webview.web.LoadingState
import com.multiplatform.webview.web.WebView
import com.multiplatform.webview.web.WebViewNavigator
import com.multiplatform.webview.web.WebViewState
import com.multiplatform.webview.web.rememberWebViewNavigator
import com.multiplatform.webview.web.rememberWebViewState
import io.github.aakira.napier.Napier
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.logs.category.WelcomeLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.LoginState
import me.matsumo.fanbox.core.model.SimpleAlertContents
import me.matsumo.fanbox.core.repository.cookie.FANBOX_WEBVIEW_USER_AGENT
import me.matsumo.fanbox.core.repository.pop.PopFallbackStep
import me.matsumo.fanbox.core.repository.pop.PopIndexedDbState
import me.matsumo.fanbox.core.repository.pop.PopProbeResult
import me.matsumo.fanbox.core.repository.pop.extractPopModeLabel
import me.matsumo.fanbox.core.repository.pop.isFanboxPopUrl
import me.matsumo.fanbox.core.repository.pop.sanitizePopLastPath
import me.matsumo.fanbox.core.repository.pop.webErrorCode
import me.matsumo.fanbox.core.repository.pop.webStepsLabel
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.welcome_login_title
import me.matsumo.fanbox.core.resources.welcome_login_web_help
import me.matsumo.fanbox.core.ui.component.PixiViewTopBar
import me.matsumo.fanbox.core.ui.extensition.ToastExtension
import me.matsumo.fanbox.core.ui.pop.POP_INDEXED_DB_CHECK_SCRIPT
import me.matsumo.fanbox.core.ui.pop.POP_OBSERVER_ORIGIN
import me.matsumo.fanbox.core.ui.pop.PopObserverEvent
import me.matsumo.fanbox.core.ui.pop.PopWebViewObserverHandle
import me.matsumo.fanbox.core.ui.pop.attachPopWebViewObserver
import me.matsumo.fanbox.core.ui.pop.parsePopObserverMessage
import me.matsumo.fanbox.feature.welcome.LoginCheckTrigger
import me.matsumo.fanbox.feature.welcome.loginFailureMessage
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WelcomeWebScreen(
    navigateToLoginAlert: (SimpleAlertContents) -> Unit,
    navigateToLoginDebugAlert: (SimpleAlertContents, () -> Unit) -> Unit,
    terminate: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WelcomeWebViewModel = koinViewModel(),
    snackExtension: ToastExtension = koinInject(),
) {
    val fanboxOrigin = "https://www.fanbox.cc"
    val fanboxUrl = "$fanboxOrigin/login"
    val fanboxRedirectUrl = "$fanboxOrigin/creators/find"

    val webViewState = rememberWebViewState("$fanboxUrl?return_to=$fanboxRedirectUrl")
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentCookies = remember { mutableStateListOf<Cookie>() }
    val popTracker = remember { WelcomeWebPopTracker() }
    var isDisplayHelpDialog by remember { mutableStateOf(false) }
    var checkedSessionId by remember { mutableStateOf<String?>(null) }
    var isLoggedIn by remember { mutableStateOf(false) }
    var isProbingPop by remember { mutableStateOf(false) }
    var webPopUrl by remember { mutableStateOf<String?>(null) }

    suspend fun refreshFanboxCookies(): String? {
        // FANBOX オリジンの Cookie だけを保持する。ログインは oauth.secure.pixiv.net を経由するが、
        // そのオリジンの Cookie は FANBOX のリクエストに不要であり、保存すると以降のすべての
        // リクエストに送信され続ける。
        val fanboxCookies = webViewState.cookieManager.getCookies(fanboxOrigin)
        currentCookies.clear()
        currentCookies.addAll(fanboxCookies)

        return currentCookies.find { it.name == "FANBOXSESSID" }?.value
    }

    suspend fun completeLoginIfValid(loginState: LoginState) {
        val isSaved = loginState is LoginState.LoggedIn && viewModel.saveCookies(currentCookies)
        if (isSaved) {
            isLoggedIn = true
            viewModel.onLoginCompleted(
                isForcedPop = popTracker.isForced,
                isWebPopSucceeded = popTracker.isWebPopSucceeded,
            )
            terminate.invoke()
            return
        }

        snackExtension.show(
            snackbarHostState = snackbarHostState,
            message = getString(loginState.loginFailureMessage()),
            isSnackbar = true,
        )
    }

    suspend fun tryLogin(trigger: LoginCheckTrigger) {
        val loginState = viewModel.checkSessionId(currentCookies, trigger)
        popTracker.reportWebPopCompletedIfNeeded(
            loginState = loginState,
            fallbackUrl = webViewState.lastLoadedUrl,
        )
        completeLoginIfValid(loginState)
    }

    suspend fun handlePopBlocked(
        url: String,
        source: String,
    ) {
        val sessionId = refreshFanboxCookies()
        val isUncheckedSession = sessionId != null && sessionId != checkedSessionId
        if (!isUncheckedSession) return

        // Cookie の値は認証情報そのものであり、logcat に残すと他経路から読み取られうるため出力しない。
        Napier.d { "blocked /pop during web login ($source). cookies: ${currentCookies.map { it.name }}" }
        checkedSessionId = sessionId

        val loginState = viewModel.checkSessionId(currentCookies, LoginCheckTrigger.PopBlocked)
        if (loginState !is LoginState.LoggedIn) {
            completeLoginIfValid(loginState)
            return
        }

        val probeResult = try {
            isProbingPop = true
            viewModel.probePopAfterLogin()
        } finally {
            isProbingPop = false
        }

        if (probeResult == PopProbeResult.Rejected) {
            popTracker.allowWebPop(reason = "rejected")
            checkedSessionId = null
            // navigator は requestInterceptor の後に作るため、読み込みは下の LaunchedEffect に任せる
            webPopUrl = url
            return
        }

        completeLoginIfValid(loginState)
    }

    val requestInterceptor = remember(scope) {
        createPopHandlingRequestInterceptor { url ->
            popTracker.handlePopTransition(
                url = url,
                source = "interceptor",
                onBlocked = { scope.launch { handlePopBlocked(url = url, source = "interceptor") } },
            )
        }
    }
    val navigator = rememberWebViewNavigator(
        coroutineScope = scope,
        requestInterceptor = requestInterceptor,
    )

    configureWelcomeWebViewSettings(webViewState)

    LaunchedEffect(true) {
        val forced = viewModel.isForcePopLoginPending()
        popTracker.initialize(isForced = forced, hasAppKey = viewModel.hasPopKey())
        navigateToLoginAlert.invoke(if (forced) SimpleAlertContents.LoginForPop else SimpleAlertContents.Login)
        withContext(Dispatchers.Main) { WebViewCookieManager().removeAllCookies() }
    }

    // どの画面で利用者が諦めたかを数える。認証画面で止まったのか、ログイン後の FANBOX まで戻れなかったのかを分けるため。
    DisposableEffect(Unit) {
        onDispose {
            popTracker.reportClosed(
                lastHost = webViewState.lastLoadedUrl?.urlHost().orEmpty(),
                isLoggedIn = isLoggedIn,
            )
        }
    }

    LaunchedEffect(webViewState.lastLoadedUrl) {
        handleWelcomePageLoaded(
            url = webViewState.lastLoadedUrl,
            redirectUrl = fanboxRedirectUrl,
            popTracker = popTracker,
            refreshSessionId = ::refreshFanboxCookies,
            getCookieNames = { currentCookies.map { it.name } },
            getCheckedSessionId = { checkedSessionId },
            setCheckedSessionId = { checkedSessionId = it },
            onStopLoading = { navigator.stopLoading() },
            onPopBlocked = { url -> handlePopBlocked(url = url, source = "url_observer") },
            onTryLogin = ::tryLogin,
        )
    }

    // 同じフレームの中で読み込みと消去を行うため、handlePopBlocked が書いた URL を取りこぼさない
    val pendingWebPopUrl = webPopUrl
    SideEffect {
        loadWebPopUrl(navigator = navigator, url = pendingWebPopUrl)
        webPopUrl = null
    }

    // 読み込み状態の変化で再 composition させるため、判定は composition の中で読む。
    // markPopDbChecked で 1 回だけに絞るため、再 composition のたびに SideEffect が走っても確認は重ならない
    val shouldCheckPopDb = popTracker.shouldCheckPopDb(webViewState.loadingState, webViewState.lastLoadedUrl)
    SideEffect {
        if (shouldCheckPopDb) {
            popTracker.markPopDbChecked()
            navigator.evaluateJavaScript(POP_INDEXED_DB_CHECK_SCRIPT)
        }
    }

    Scaffold(
        modifier = modifier.background(MaterialTheme.colorScheme.surface),
        topBar = {
            PixiViewTopBar(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.welcome_login_title),
                actionsIcon = null,
                onClickNavigation = { terminate.invoke() },
                onClickActions = {
                    navigateToLoginDebugAlert.invoke(SimpleAlertContents.LoginDebug) {
                        viewModel.debugLogin()
                        terminate.invoke()
                    }
                },
            )
        },
        bottomBar = {
            WelcomeWebBottomBar(
                modifier = Modifier.fillMaxWidth(),
                onHelpClick = { isDisplayHelpDialog = true },
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
    ) { padding ->
        WelcomeWebContent(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            webViewState = webViewState,
            navigator = navigator,
            isProbingPop = isProbingPop,
            onObserverEvent = popTracker::onObserverEvent,
        )
    }

    if (isDisplayHelpDialog) {
        WelcomeWebDialog(
            currentUrl = webViewState.lastLoadedUrl.orEmpty(),
            currentCookies = currentCookies.map { "${it.name}=${it.value}" }.toImmutableList(),
            onDismissRequest = { isDisplayHelpDialog = false },
            onClickLogin = {
                scope.launch {
                    isDisplayHelpDialog = false
                    tryLogin(LoginCheckTrigger.Help)
                }
            },
        )
    }
}

/** ログイン画面内の `/pop` 検知・観測・ログ記録をまとめて管理する状態ホルダー。 */
private class WelcomeWebPopTracker {
    private val observedPopSteps = mutableListOf<PopFallbackStep>()
    private var isForcedPop = false
    private var hasAppPopKey = false
    private var hasHandledPop = false
    private var webPopReason: String? = null
    private var webPopStartedAt: ComparableTimeMark? = null
    private var popDbState = PopIndexedDbState.Unknown
    private var lastObservedPopUrl: String? = null
    private var hasCheckedPopDb = false

    val isForced: Boolean
        get() = isForcedPop

    val isWebPopSucceeded: Boolean
        get() = observedPopSteps.any { step ->
            val isKeyStep = step.step == "verify" || step.step == "register"
            isKeyStep && step.statusCode == 200
        }

    var isWebPopAllowed by mutableStateOf(false)
        private set

    fun initialize(
        isForced: Boolean,
        hasAppKey: Boolean,
    ) {
        isForcedPop = isForced
        hasAppPopKey = hasAppKey
    }

    fun handlePopTransition(
        url: String,
        source: String,
        onBlocked: () -> Unit,
    ): Boolean {
        if (hasHandledPop) return isWebPopAllowed

        hasHandledPop = true
        WelcomeLog.webLoginPopDetected(
            source = source,
            mode = extractPopModeLabel(url),
            isForced = isForcedPop,
            hasAppKey = hasAppPopKey,
        ).send()

        if (isForcedPop) {
            allowWebPop(reason = "forced")
            return true
        }

        onBlocked()
        return false
    }

    fun allowWebPop(reason: String) {
        isWebPopAllowed = true
        webPopReason = reason
        webPopStartedAt = TimeSource.Monotonic.markNow()
        observedPopSteps.clear()
        popDbState = PopIndexedDbState.Unknown
        hasCheckedPopDb = false
    }

    fun onObserverEvent(event: PopObserverEvent) {
        when (event) {
            is PopObserverEvent.Step -> observedPopSteps.add(event.step)
            is PopObserverEvent.PopDb -> popDbState = event.state
            is PopObserverEvent.Location -> lastObservedPopUrl = "$POP_OBSERVER_ORIGIN${event.path}"
        }
    }

    fun shouldCheckPopDb(
        loadingState: LoadingState,
        lastLoadedUrl: String?,
    ): Boolean {
        val isPendingCheck = isWebPopAllowed && !hasCheckedPopDb
        val isFinishedOnPop = loadingState is LoadingState.Finished && isFanboxPopUrl(lastLoadedUrl)

        return isPendingCheck && isFinishedOnPop
    }

    fun markPopDbChecked() {
        hasCheckedPopDb = true
    }

    fun reportWebPopCompletedIfNeeded(
        loginState: LoginState,
        fallbackUrl: String?,
    ) {
        val reason = webPopReason ?: return
        val startedAt = webPopStartedAt ?: return

        webPopReason = null
        WelcomeLog.loginPopWebCompleted(
            reason = reason,
            steps = observedPopSteps.webStepsLabel(),
            errorCode = observedPopSteps.webErrorCode(),
            lastPath = sanitizePopLastPath(lastObservedPopUrl ?: fallbackUrl),
            popDb = popDbState.label,
            elapsedS = startedAt.elapsedNow().inWholeSeconds.toInt(),
            loginResult = loginState.toLogResultLabel(),
        ).send()
    }

    fun reportClosed(
        lastHost: String,
        isLoggedIn: Boolean,
    ) {
        WelcomeLog.webLoginClosed(
            lastHost = lastHost,
            isLoggedIn = isLoggedIn,
            isForced = isForcedPop,
            popDetected = hasHandledPop,
        ).send()
    }
}

// ページを読み込むたびに Cookie を取り直し、ログインが終わっていれば確かめに行く。
@Suppress("LongParameterList")
private suspend fun handleWelcomePageLoaded(
    url: String?,
    redirectUrl: String,
    popTracker: WelcomeWebPopTracker,
    refreshSessionId: suspend () -> String?,
    getCookieNames: () -> List<String>,
    getCheckedSessionId: () -> String?,
    setCheckedSessionId: (String) -> Unit,
    onStopLoading: () -> Unit,
    onPopBlocked: suspend (String) -> Unit,
    onTryLogin: suspend (LoginCheckTrigger) -> Unit,
) {
    if (url != null && isFanboxPopUrl(url)) {
        var shouldTriggerBlocked = false
        val isAllowed = popTracker.handlePopTransition(
            url = url,
            source = "url_observer",
            onBlocked = { shouldTriggerBlocked = true },
        )
        if (!isAllowed) onStopLoading()
        if (shouldTriggerBlocked) onPopBlocked(url)
        return
    }

    val sessionId = refreshSessionId()
    val shouldCheck = shouldCheckWebLogin(
        url = url,
        redirectUrl = redirectUrl,
        sessionId = sessionId,
        checkedSessionId = getCheckedSessionId(),
    )
    if (!shouldCheck) return

    // Cookie の値は認証情報そのものであり、logcat に残すと他経路から読み取られうるため出力しない。
    Napier.d { "try login. current url: $url, cookies: ${getCookieNames()}" }

    if (sessionId != null) setCheckedSessionId(sessionId)
    onTryLogin(loginTriggerOf(url, redirectUrl))
}

@Composable
private fun WelcomeWebBottomBar(
    onHelpClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        HorizontalDivider(modifier = Modifier.fillMaxWidth())

        Button(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            onClick = onHelpClick,
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        ) {
            Icon(
                modifier = Modifier.size(18.dp),
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                tint = MaterialTheme.colorScheme.onPrimary,
                contentDescription = null,
            )

            Text(
                modifier = Modifier.padding(start = 8.dp),
                text = stringResource(Res.string.welcome_login_web_help),
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Composable
private fun WelcomeWebContent(
    webViewState: WebViewState,
    navigator: WebViewNavigator,
    isProbingPop: Boolean,
    onObserverEvent: (PopObserverEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnObserverEvent by rememberUpdatedState(onObserverEvent)
    var observerHandle by remember { mutableStateOf<PopWebViewObserverHandle?>(null) }

    Box(modifier = modifier) {
        WebView(
            modifier = Modifier.fillMaxSize(),
            state = webViewState,
            navigator = navigator,
            onCreated = { nativeWebView ->
                observerHandle = attachPopWebViewObserver(
                    webView = nativeWebView,
                    onMessage = { raw ->
                        parsePopObserverMessage(raw)?.let(currentOnObserverEvent)
                    },
                )
            },
            onDispose = {
                observerHandle?.detach()
                observerHandle = null
            },
        )

        if (isProbingPop) {
            LinearProgressIndicator(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
            )
        } else {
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
}

private fun configureWelcomeWebViewSettings(webViewState: WebViewState) {
    webViewState.webSettings.apply {
        isJavaScriptEnabled = true
        customUserAgentString = FANBOX_WEBVIEW_USER_AGENT

        androidWebSettings.apply {
            domStorageEnabled = true
            isJavaScriptEnabled = true
        }
    }
}

private fun createPopHandlingRequestInterceptor(
    onPopRequest: (String) -> Boolean,
): RequestInterceptor = object : RequestInterceptor {
    override fun onInterceptUrlRequest(
        request: WebRequest,
        navigator: WebViewNavigator,
    ): WebRequestInterceptResult {
        if (!isFanboxPopUrl(request.url)) return WebRequestInterceptResult.Allow

        return if (onPopRequest(request.url)) {
            WebRequestInterceptResult.Allow
        } else {
            WebRequestInterceptResult.Reject
        }
    }
}

private fun loginTriggerOf(
    url: String?,
    redirectUrl: String,
): LoginCheckTrigger = if (url == redirectUrl) LoginCheckTrigger.Redirect else LoginCheckTrigger.FanboxPage

private fun LoginState.toLogResultLabel(): String = when (this) {
    is LoginState.LoggedIn -> "logged_in"
    LoginState.LoggedOut -> "logged_out"
    LoginState.SessionUnreadable -> "session_unreadable"
    is LoginState.Unverified -> "unverified"
}

// 確定拒否のあと、ログイン WebView で /pop を開き直す。url が null なら何もしない。
private fun loadWebPopUrl(
    navigator: WebViewNavigator,
    url: String?,
) {
    if (url != null) navigator.loadUrl(url)
}
