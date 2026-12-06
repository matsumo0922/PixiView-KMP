package me.matsumo.fanbox.core.repository.diagnostic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.matsumo.fanbox.core.model.fanbox.Cursor
import me.matsumo.fankt.fanbox.FanboxException
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 診断で同じ呼び出しを試し直せる、副作用のない取得処理。
 *
 * コメントの投稿や既読化のように状態を変える操作を診断から実行しないよう、取得処理だけをここに列挙する。
 */
sealed interface DiagnosticTarget {
    /** ホームの投稿一覧。[cursor] は失敗したページを表し、先頭のページでは null。 */
    data class HomePosts(val cursor: Cursor?) : DiagnosticTarget

    /** 支援中の投稿一覧。[cursor] は失敗したページを表し、先頭のページでは null。 */
    data class SupportedPosts(val cursor: Cursor?) : DiagnosticTarget

    /** 投稿の詳細。[postId] は診断の出力に含めない。 */
    data class PostDetail(val postId: String) : DiagnosticTarget
}

/**
 * 直近に失敗した FANBOX API の呼び出し。
 *
 * [redirectTo] は伏せていない URL のため、診断の出力には [scrubUrl] を通してから含める。
 * [target] は試し直せる取得処理の場合だけ持つ。
 */
class RecordedFanboxFailure(
    val endpoint: String,
    val statusCode: Int?,
    val errorCode: String?,
    val redirectTo: String?,
    val recordedAt: Instant,
    val target: DiagnosticTarget?,
)

/**
 * FANBOX API の直近の失敗を、診断で同じ呼び出しを調べられるよう記録する。
 *
 * 利用者が診断を始めるのはエラー画面を見た直後のため、プロセスの中で最後の 1 件だけを持つ。
 */
class FanboxFailureRecorder {
    var lastFailure: RecordedFanboxFailure? = null
        private set

    fun record(exception: FanboxException, target: DiagnosticTarget?) {
        val root = exception.rawBody?.let { body -> runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() }

        lastFailure = RecordedFanboxFailure(
            endpoint = exception.endpoint,
            statusCode = exception.statusCode,
            errorCode = root?.let(::errorCodeOf),
            redirectTo = root?.let(::redirectToOf),
            recordedAt = Clock.System.now(),
            target = target,
        )
    }
}

/** 応答の最上位の `error` を返す。 */
internal fun errorCodeOf(root: JsonObject): String? = (root["error"] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** 応答の `body.redirectTo` を返す。 */
internal fun redirectToOf(root: JsonObject): String? = ((root["body"] as? JsonObject)?.get("redirectTo") as? JsonPrimitive)
    ?.takeIf { it.isString }
    ?.content
