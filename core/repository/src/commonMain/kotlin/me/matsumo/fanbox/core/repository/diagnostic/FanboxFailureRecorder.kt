package me.matsumo.fanbox.core.repository.diagnostic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.matsumo.fankt.fanbox.FanboxException
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 直近に失敗した FANBOX API の呼び出し。
 *
 * [redirectTo] は伏せていない URL のため、診断の出力には [scrubUrl] を通してから含める。
 * [retry] は失敗した呼び出しをアプリの通常の通信でやり直す。
 */
class RecordedFanboxFailure(
    val endpoint: String,
    val statusCode: Int?,
    val errorCode: String?,
    val redirectTo: String?,
    val recordedAt: Instant,
    val retry: suspend () -> Unit,
)

/**
 * FANBOX API の直近の失敗を、診断で同じ呼び出しを調べられるよう記録する。
 *
 * 利用者が診断を始めるのはエラー画面を見た直後のため、プロセスの中で最後の 1 件だけを持つ。
 */
class FanboxFailureRecorder {
    var lastFailure: RecordedFanboxFailure? = null
        private set

    fun record(exception: FanboxException, retry: suspend () -> Unit) {
        val root = exception.rawBody?.let { body -> runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() }

        lastFailure = RecordedFanboxFailure(
            endpoint = exception.endpoint,
            statusCode = exception.statusCode,
            errorCode = root?.stringAt("error"),
            redirectTo = (root?.get("body") as? JsonObject)?.stringAt("redirectTo"),
            recordedAt = Clock.System.now(),
            retry = retry,
        )
    }

    private fun JsonObject.stringAt(key: String): String? = runCatching { get(key)?.jsonPrimitive?.content }.getOrNull()
}
