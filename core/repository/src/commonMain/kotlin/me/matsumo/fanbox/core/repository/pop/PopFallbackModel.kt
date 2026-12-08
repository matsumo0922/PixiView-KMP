package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fankt.fanbox.FanboxCookieRecord
import me.matsumo.fankt.fanbox.pop.FanboxPopError

/** WebView による PoP の予備手続きの終了理由。 */
enum class PopFallbackOutcome(val label: String) {
    /** `/pop` 以外の FANBOX ページ（戻り先）へ移った。 */
    Returned("returned"),

    /** 利用者がシートを閉じた。 */
    Closed("closed"),

    /** ページの読み込みに失敗した。 */
    LoadError("load_error"),

    /** ログイン・ログアウト画面へ移った。 */
    LoginRedirect("login_redirect"),

    /** UI ホストが前面に無いか、ログイン画面を表示中だったため試さなかった。 */
    Skipped("skipped"),
}

/** WebView の IndexedDB に `fanbox_pop` が存在するか。 */
enum class PopIndexedDbState(val label: String) {
    /** `fanbox_pop` が存在する。 */
    Present("true"),

    /** `fanbox_pop` が存在しない。 */
    Absent("false"),

    /** API 未対応や取得失敗のため不明。 */
    Unknown("unknown"),
}

/**
 * WebView 内で観測した `pop.*` リクエスト 1 件の結果。
 *
 * [step] は `challenge` / `register` / `verify` のいずれか。
 * [errorCode] は 2xx 以外の応答の `error` 値をサニタイズした値（既知の形または `other`）。
 */
data class PopFallbackStep(
    val step: String,
    val statusCode: Int?,
    val errorCode: String? = null,
) {
    /** 要約用の表記（例: `challenge:200`, `verify:401/code=general_error`）。 */
    fun label(isErrorCodeIncluded: Boolean): String {
        val codeSuffix = errorCode?.takeIf { isErrorCodeIncluded }?.let { code ->
            if (code == "other") "/other" else "/code=$code"
        }.orEmpty()

        return "$step:${statusCode ?: "none"}$codeSuffix"
    }
}

/**
 * WebView による PoP の予備手続きの観測結果。
 *
 * Cookie・CSRF token・challenge・署名・本文・クエリは保持しない。
 */
data class PopFallbackReport(
    val outcome: PopFallbackOutcome,
    val popDb: PopIndexedDbState = PopIndexedDbState.Unknown,
    val steps: List<PopFallbackStep> = emptyList(),
    val lastPath: String = "none",
    val isCookieChanged: Boolean = false,
    val elapsedSeconds: Int = 0,
)

/**
 * WebView の予備手続きシートからコントローラーへ返す結果。
 *
 * [cookies] は fankt の Cookie 保存先へ戻すためだけに使用し、記録には載せない。
 */
data class PopFallbackSheetResult(
    val report: PopFallbackReport,
    val cookies: List<FanboxCookieRecord> = emptyList(),
)

/** UI ホストへ渡す WebView 予備手続きの表示要求。 */
data class PopFallbackRequest(
    val requiredError: FanboxPopError,
    val initialCookies: List<FanboxCookieRecord>,
    val onComplete: (PopFallbackSheetResult) -> Unit,
)
