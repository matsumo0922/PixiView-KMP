package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlin.time.Duration.Companion.milliseconds

/** Android のダウンロード中にプロセスを前面サービスで保護する。 */
interface DownloadService {
    fun start()
    fun stop()
}

/** サービスの開始が拒否されてもキューの処理は続行する。 */
internal class AndroidDownloadExecution(private val service: DownloadService) : DownloadExecution {
    override val requestInterval = 500.milliseconds

    override suspend fun begin(window: DownloadWindow): DownloadLease {
        runCatching { service.start() }
            .onFailure { Napier.e(it) { "Failed to request download service" } }

        return DownloadLease { service.stop() }
    }
}
