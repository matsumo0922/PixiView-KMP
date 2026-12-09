package me.matsumo.fanbox.core.repository.pop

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
