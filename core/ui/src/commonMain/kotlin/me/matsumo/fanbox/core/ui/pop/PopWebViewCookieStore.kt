package me.matsumo.fanbox.core.ui.pop

import androidx.compose.runtime.Immutable
import me.matsumo.fankt.fanbox.FanboxCookieRecord

/** PoP 予備手続きの WebView へ Cookie を準備した結果。 */
@Immutable
internal data class PopWebViewCookieSeedResult(
    val seedFailedCount: Int = 0,
    val webViewSessionIdCount: Int = 0,
)

/**
 * WebView へ [cookies] をネイティブ API で書き込み、
 * `/pop` を開く直前に `https://www.fanbox.cc/pop` へ送られる `FANBOXSESSID` の数を返す。
 *
 * 既存の WebView Cookie は削除せず上書きし、準備中の例外は内部で捕捉して結果を返す。
 */
internal expect suspend fun preparePopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult
