package me.matsumo.fanbox.feature.service

import android.content.Intent

/**
 * 新着の通知から開いた intent なら、開く画面の要求を返す。新着の通知でなければ null を返す。
 *
 * 要求の印は intent から取り除く。投稿ごとの通知の投稿詳細の URL も取り除き、画面の deep link の処理が同じ投稿詳細をもう一度開かないようにする。
 * 投稿の親はアプリだけを開く。メッセージの親は単体と同じく一覧を開く。計測に使う件数は取り除かない。
 */
fun Intent.consumeNotificationOpenRequest(): NotificationOpenRequest? {
    if (getBooleanExtra(EXTRA_OPEN_LIBRARY_MESSAGE, false)) {
        removeExtra(EXTRA_OPEN_LIBRARY_MESSAGE)
        return NotificationOpenRequest.LibraryMessage
    }

    val postUrl = dataString?.takeIf { hasExtra(EXTRA_NEW_POST_COUNT) } ?: return null
    data = null

    return NotificationOpenRequest.PostDetail(postUrl)
}
