package me.matsumo.fanbox.feature.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.aakira.napier.Napier
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** 新着を定期的に確認する。失敗時は再試行せず、次の定期実行を待つ。 */
class NewContentCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params),
    KoinComponent {
    private val checker by inject<NewContentChecker>()
    private val scheduler by inject<NewContentCheckScheduler>()
    private val notifier = AndroidNewContentNotifier(context)

    override suspend fun doWork(): Result {
        suspendRunCatching {
            checker.check(notifier) { hours -> scheduler.updateInterval(hours) }
        }.onFailure { failure ->
            Napier.w(failure) { "Failed to check new contents." }
        }

        return Result.success()
    }
}
