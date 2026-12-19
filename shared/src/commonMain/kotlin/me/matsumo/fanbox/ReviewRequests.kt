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
        report: (Boolean) -> Unit = { ReviewsLog.tryRequestReview(it).send() },
    ) {
        reservations
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                val eligible = launchCount() >= 3
                report(eligible)
                if (eligible) pending.send(Unit)
            }
    }
}
