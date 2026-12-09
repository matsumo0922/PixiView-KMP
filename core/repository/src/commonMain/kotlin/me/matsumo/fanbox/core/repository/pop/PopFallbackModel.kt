package me.matsumo.fanbox.core.repository.pop

import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fankt.fanbox.FanboxCookieRecord

/** WebView による PoP の予備手続きの終了理由。 */
enum class PopFallbackOutcome(val label: String) {
    /** 戻り先として指定した `/creators/find` へ移った。 */
    Returned("returned"),

    /** 戻り先以外の FANBOX ページ（例: `/`）へ移った。 */
    UnexpectedPage("unexpected_page"),

    /** 利用者がシートを閉じた。 */
    Closed("closed"),

    /** ページの読み込みに失敗した。 */
    LoadError("load_error"),

    /** ログイン・ログアウト画面へ移った。 */
    LoginRedirect("login_redirect"),

    /** ログインし直したアカウントが元のアカウントと異なったため反映しなかった。 */
    AccountMismatch("account_mismatch"),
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
    val initialHasSessionId: Boolean = false,
    val initialCookieCount: Int = 0,
    val seedFailedCount: Int = 0,
    val webViewSessionIdCount: Int = 0,
    val viaLogin: Boolean = false,
) {
    /**
     * 予備手続きが成功したとみなせるか。
     *
     * 戻り先へ到達したことに加え、WebView 内で鍵の手順（`register` / `verify`）を観測できた場合は
     * その最後の鍵の手順が 2xx であることを要求する。鍵の手順を観測できていない端末では URL 判定に従う。
     */
    val isFallbackSucceeded: Boolean
        get() {
            if (outcome != PopFallbackOutcome.Returned) return false

            val lastKeyStep = steps.lastOrNull { step -> step.step == "register" || step.step == "verify" }
                ?: return true

            return lastKeyStep.statusCode in 200..299
        }
}

/**
 * WebView の予備手続きシートから呼び出し元へ返す結果。
 *
 * [cookies] は fankt の Cookie 保存先へ戻すためだけに使用し、記録には載せない。
 */
data class PopFallbackSheetResult(
    val report: PopFallbackReport,
    val cookies: List<FanboxCookieRecord> = emptyList(),
)

/** PoP 予備手続きで回収した Cookie の反映結果。 */
enum class PopFallbackCookieApplyResult {
    /** 保存済みの Cookie と変化がなかった。 */
    Unchanged,

    /** Cookie を反映した。 */
    Applied,

    /** 別のアカウントでログインされたため反映せず、元のセッションを維持した。 */
    AccountMismatch,
}

/**
 * PoP 予備手続きの Cookie 反映時に保存先を全置換（`reset = true`）すべきかを判定する。
 *
 * WebView 内でログインし直して `FANBOXSESSID` が新しくなった場合は、旧セッションに紐づく Cookie を
 * 残さないよう全置換する。
 */
fun shouldResetCookiesOnPopFallback(
    viaLogin: Boolean,
    isSessionChanged: Boolean,
): Boolean = viaLogin && isSessionChanged

/**
 * シートを開く前のユーザー ID と、回収した Cookie で取得したユーザー ID が別アカウントかを判定する。
 *
 * どちらかが取得できなかった場合（`null`）は誤検出でログイン済みユーザーを締め出さないよう一致とみなす。
 */
fun isPopFallbackAccountMismatch(
    expectedUserId: UserId?,
    actualUserId: UserId?,
): Boolean {
    val hasBothUserIds = expectedUserId != null && actualUserId != null

    return hasBothUserIds && actualUserId != expectedUserId
}
