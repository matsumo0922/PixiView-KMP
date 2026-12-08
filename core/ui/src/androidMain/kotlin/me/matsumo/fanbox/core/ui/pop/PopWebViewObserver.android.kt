package me.matsumo.fanbox.core.ui.pop

import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.multiplatform.webview.web.NativeWebView
import io.github.aakira.napier.Napier

internal actual fun attachPopWebViewObserver(
    webView: NativeWebView,
    onMessage: (String) -> Unit,
): PopWebViewObserverHandle {
    val supportsDocumentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
    val supportsWebMessage = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    if (!supportsDocumentStart || !supportsWebMessage) {
        return NoOpPopWebViewObserverHandle
    }

    val allowedOrigins = setOf(POP_OBSERVER_ORIGIN)
    val scriptHandler: ScriptHandler? = runCatching {
        WebViewCompat.addWebMessageListener(
            webView,
            POP_OBSERVER_BRIDGE_NAME,
            allowedOrigins,
        ) { _, message, _, _, _ ->
            message.data?.let(onMessage)
        }
        WebViewCompat.addDocumentStartJavaScript(
            webView,
            POP_DOCUMENT_START_SCRIPT,
            allowedOrigins,
        )
    }.onFailure { failure ->
        Napier.w(failure) { "Failed to attach Android PoP WebView observer." }
    }.getOrNull()

    return object : PopWebViewObserverHandle {
        override fun detach() {
            runCatching {
                scriptHandler?.remove()
                WebViewCompat.removeWebMessageListener(webView, POP_OBSERVER_BRIDGE_NAME)
            }.onFailure { failure ->
                Napier.w(failure) { "Failed to detach Android PoP WebView observer." }
            }
        }
    }
}

/** 観測スクリプトを登録できなかった場合に使う空のハンドル。 */
private object NoOpPopWebViewObserverHandle : PopWebViewObserverHandle {
    override fun detach() = Unit
}
