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
 * WebView の FANBOX ドメインの既存 Cookie を削除してから [cookies] を書き込み、
 * `/pop` を開く直前に WebView から読める `FANBOXSESSID` の数を返す。
 *
 * `accounts.pixiv.net` など pixiv 側の Cookie は削除しない。
 */
internal expect suspend fun preparePopWebViewCookies(
    cookies: List<FanboxCookieRecord>,
    nowEpochMilliseconds: Long,
): PopWebViewCookieSeedResult
