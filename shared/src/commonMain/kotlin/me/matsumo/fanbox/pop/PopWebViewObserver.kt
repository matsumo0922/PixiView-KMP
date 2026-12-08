package me.matsumo.fanbox.pop

import com.multiplatform.webview.web.NativeWebView
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.matsumo.fanbox.core.repository.pop.PopFallbackStep
import me.matsumo.fanbox.core.repository.pop.PopIndexedDbState
import me.matsumo.fanbox.core.repository.pop.sanitizePopErrorCode

/** WebView 内の JS 観測イベントを受け取るブリッジ名。 */
internal const val POP_OBSERVER_BRIDGE_NAME = "pixiviewPopObserver"

/** 観測スクリプトの注入とメッセージ受信を許可するオリジン。 */
internal const val POP_OBSERVER_ORIGIN = "https://www.fanbox.cc"

/** WebView からアプリ側ブリッジへ JSON メッセージを送る共通 JS 関数。 */
private val POP_SEND_HELPER_JS: String = """
    function send(payload) {
      try {
        var msg = JSON.stringify(payload);
        if (window.$POP_OBSERVER_BRIDGE_NAME && typeof window.$POP_OBSERVER_BRIDGE_NAME.postMessage === 'function') {
          window.$POP_OBSERVER_BRIDGE_NAME.postMessage(msg);
        } else if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.$POP_OBSERVER_BRIDGE_NAME) {
          window.webkit.messageHandlers.$POP_OBSERVER_BRIDGE_NAME.postMessage(msg);
        }
      } catch (_) {}
    }
""".trimIndent()

/**
 * ページ読み込み開始時に注入し、`api.fanbox.cc/pop.*` の応答から手順名・HTTP status・`error` コードだけを観測する JS。
 *
 * `fetch` の応答本文は必ず `response.clone()` から読み、FANBOX 本体の処理に影響させない。
 * challenge・署名・Cookie・本文そのものはアプリへ渡さない。
 */
internal val POP_DOCUMENT_START_SCRIPT: String = """
(function() {
  try {
    if (location.origin !== '$POP_OBSERVER_ORIGIN') return;
    if (window.__pvPopObserved) return;
    window.__pvPopObserved = true;
    var codeRegex = /^[a-z][a-z_]{2,31}$/;
$POP_SEND_HELPER_JS
    function reportLocation() {
      try {
        if (location.origin === '$POP_OBSERVER_ORIGIN' && typeof location.pathname === 'string') {
          send({ type: 'location', path: location.pathname });
        }
      } catch (_) {}
    }
    if (typeof history !== 'undefined') {
      if (typeof history.pushState === 'function') {
        var origPushState = history.pushState;
        history.pushState = function() {
          var result = origPushState.apply(this, arguments);
          reportLocation();
          return result;
        };
      }
      if (typeof history.replaceState === 'function') {
        var origReplaceState = history.replaceState;
        history.replaceState = function() {
          var result = origReplaceState.apply(this, arguments);
          reportLocation();
          return result;
        };
      }
    }
    window.addEventListener('popstate', reportLocation);
    function stepOf(url) {
      if (typeof url !== 'string' || url.indexOf('api.fanbox.cc/pop.') === -1) return null;
      if (url.indexOf('pop.createChallenge') !== -1) return 'challenge';
      if (url.indexOf('pop.registerKey') !== -1) return 'register';
      if (url.indexOf('pop.verifySignature') !== -1) return 'verify';
      return null;
    }
    function errorCodeOf(status, text) {
      if (typeof status !== 'number' || (status >= 200 && status < 300)) return null;
      if (typeof text !== 'string' || !text) return null;
      try {
        var parsed = JSON.parse(text);
        if (!parsed || typeof parsed.error !== 'string' || !parsed.error) return null;
        return codeRegex.test(parsed.error) ? parsed.error : 'other';
      } catch (_) {
        return null;
      }
    }
    function report(step, status, text) {
      send({ type: 'step', step: step, status: status, errorCode: errorCodeOf(status, text) });
    }
    if (typeof window.fetch === 'function') {
      var origFetch = window.fetch;
      window.fetch = function(input) {
        var url = typeof input === 'string' ? input : String((input && input.url) || input || '');
        var step = stepOf(url);
        var promise = origFetch.apply(this, arguments);
        if (!step) return promise;
        return promise.then(function(res) {
          try {
            var status = res && typeof res.status === 'number' ? res.status : null;
            res.clone().text().then(function(text) {
              report(step, status, text);
            }).catch(function() {
              report(step, status, '');
            });
          } catch (_) {}
          return res;
        }, function(err) {
          try { report(step, null, ''); } catch (_) {}
          throw err;
        });
      };
    }
    if (typeof XMLHttpRequest !== 'undefined' && XMLHttpRequest.prototype) {
      var origOpen = XMLHttpRequest.prototype.open;
      var origSend = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function(method, url) {
        try { this.__pvPopUrl = typeof url === 'string' ? url : String(url || ''); } catch (_) {}
        return origOpen.apply(this, arguments);
      };
      XMLHttpRequest.prototype.send = function() {
        try {
          var step = stepOf(this.__pvPopUrl);
          if (step) {
            this.addEventListener('loadend', function() {
              try {
                var status = this.status || null;
                var text = (this.responseType === '' || this.responseType === 'text') ? this.responseText : '';
                report(step, status, text);
              } catch (_) {}
            });
          }
        } catch (_) {}
        return origSend.apply(this, arguments);
      };
    }
  } catch (_) {}
})();
""".trimIndent()

/** `indexedDB.databases()` に `fanbox_pop` が存在するかどうか（名前のみ）を調べる JS。 */
internal val POP_INDEXED_DB_CHECK_SCRIPT: String = """
(function() {
  try {
    if (location.origin !== '$POP_OBSERVER_ORIGIN') return;
$POP_SEND_HELPER_JS
    if (typeof indexedDB === 'undefined' || typeof indexedDB.databases !== 'function') {
      send({ type: 'pop_db', state: 'unknown' });
      return;
    }
    indexedDB.databases().then(function(dbs) {
      var found = Array.isArray(dbs) && dbs.some(function(db) { return db && db.name === 'fanbox_pop'; });
      send({ type: 'pop_db', state: found ? 'true' : 'false' });
    }).catch(function() {
      send({ type: 'pop_db', state: 'unknown' });
    });
  } catch (_) {}
})();
""".trimIndent()

/** WebView 内の JS 観測からアプリへ渡されるイベント。 */
internal sealed interface PopObserverEvent {
    /** `api.fanbox.cc/pop.*` の 1 件の応答。 */
    data class Step(val step: PopFallbackStep) : PopObserverEvent

    /** `indexedDB.databases()` の `fanbox_pop` 有無。 */
    data class PopDb(val state: PopIndexedDbState) : PopObserverEvent

    /** `history.pushState` / `replaceState` / `popstate` によるパス遷移（クエリなし）。 */
    data class Location(val path: String) : PopObserverEvent
}

/** 観測スクリプトとメッセージリスナーを解除するためのハンドル。 */
internal interface PopWebViewObserverHandle {
    /** 登録したスクリプトとリスナーを解除する。 */
    fun detach()
}

/** プラットフォーム固有の WebView へ documentStart スクリプトとメッセージ受信を登録する。 */
internal expect fun attachPopWebViewObserver(
    webView: NativeWebView,
    onMessage: (String) -> Unit,
): PopWebViewObserverHandle

/** JS から受信した JSON メッセージを [PopObserverEvent] へ変換する。不正な入力は `null` を返す。 */
internal fun parsePopObserverMessage(raw: String?): PopObserverEvent? {
    if (raw.isNullOrBlank()) return null

    val jsonObject = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
    val type = jsonObject["type"]?.jsonPrimitive?.contentOrNull ?: return null

    return when (type) {
        "step" -> parseStepEvent(jsonObject)
        "pop_db" -> parsePopDbEvent(jsonObject)
        "location" -> jsonObject["path"]?.jsonPrimitive?.contentOrNull?.let(PopObserverEvent::Location)
        else -> null
    }
}

private fun parseStepEvent(jsonObject: JsonObject): PopObserverEvent.Step? {
    val step = jsonObject["step"]?.jsonPrimitive?.contentOrNull ?: return null
    if (step !in setOf("challenge", "register", "verify")) return null

    val status = jsonObject["status"]?.jsonPrimitive?.intOrNull
    val errorCode = sanitizePopErrorCode(jsonObject["errorCode"]?.jsonPrimitive?.contentOrNull)

    return PopObserverEvent.Step(
        step = PopFallbackStep(
            step = step,
            statusCode = status,
            errorCode = errorCode,
        ),
    )
}

private fun parsePopDbEvent(jsonObject: JsonObject): PopObserverEvent.PopDb {
    val state = when (jsonObject["state"]?.jsonPrimitive?.contentOrNull) {
        "true" -> PopIndexedDbState.Present
        "false" -> PopIndexedDbState.Absent
        else -> PopIndexedDbState.Unknown
    }

    return PopObserverEvent.PopDb(state)
}
