package me.matsumo.fanbox.core.ui.pop

import com.multiplatform.webview.web.NativeWebView
import io.github.aakira.napier.Napier
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.darwin.NSObject

internal actual fun attachPopWebViewObserver(
    webView: NativeWebView,
    onMessage: (String) -> Unit,
): PopWebViewObserverHandle {
    val contentController = webView.configuration.userContentController
    val messageHandler = PopScriptMessageHandler(onMessage)
    val userScript = WKUserScript(
        source = POP_DOCUMENT_START_SCRIPT,
        injectionTime = WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart,
        forMainFrameOnly = true,
    )

    runCatching {
        contentController.addUserScript(userScript)
        contentController.addScriptMessageHandler(messageHandler, POP_OBSERVER_BRIDGE_NAME)
    }.onFailure { failure ->
        Napier.w(failure) { "Failed to attach iOS PoP WebView observer." }
    }

    return object : PopWebViewObserverHandle {
        override fun detach() {
            runCatching {
                contentController.removeScriptMessageHandlerForName(POP_OBSERVER_BRIDGE_NAME)
                contentController.removeAllUserScripts()
            }.onFailure { failure ->
                Napier.w(failure) { "Failed to detach iOS PoP WebView observer." }
            }
        }
    }
}

/** `WKWebView` からの観測メッセージを受け取るハンドラー。 */
private class PopScriptMessageHandler(
    private val onMessage: (String) -> Unit,
) : NSObject(),
    WKScriptMessageHandlerProtocol {
    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        if (didReceiveScriptMessage.frameInfo.securityOrigin.host != "www.fanbox.cc") return
        val body = didReceiveScriptMessage.body as? String ?: return
        onMessage(body)
    }
}
