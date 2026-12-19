package me.matsumo.fanbox

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import me.matsumo.fanbox.core.logs.category.ReviewsLog
import me.matsumo.fanbox.core.logs.logger.send

/** ダウンロード予約の開始ごとに判定し、画面の停止中は最新のレビュー依頼だけを保持する。 */
internal class ReviewRequests {
    private val pending = Channel<Unit>(Channel.CONFLATED)
    val requests = pending.receiveAsFlow()

    suspend fun observe(
        reservations: Flow<List<*>>,
        launchCount: suspend () -> Int,
        report: (Boolean) -> Unit = { isEligible -> ReviewsLog.tryRequestReview(isEligible).send() },
    ) {
        // 予約が増減するたびではなく、空から空でない状態に変わったときだけ判定する
        reservations
            .map { reservingPosts -> reservingPosts.isNotEmpty() }
            .distinctUntilChanged()
            .filter { hasReservingPosts -> hasReservingPosts }
            .collect {
                // 使い始めたばかりのユーザーには依頼しない
                val isEligible = launchCount() >= 3

                report(isEligible)

                if (isEligible) pending.send(Unit)
            }
    }
}
