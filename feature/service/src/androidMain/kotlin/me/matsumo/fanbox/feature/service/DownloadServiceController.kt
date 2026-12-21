package me.matsumo.fanbox.feature.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import me.matsumo.fanbox.core.repository.DownloadService

/** サービスの生成より先にキューが完了した場合も、前面化後に停止要求を受け取れるようにする。 */
internal class DownloadServiceController(private val context: Context) : DownloadService {
    private val requested = MutableStateFlow(false)

    override fun start() {
        val intent = Intent(context, DownloadPostService::class.java)

        requested.value = true
        ContextCompat.startForegroundService(context, intent)
    }

    override fun stop() {
        requested.value = false
    }

    suspend fun awaitStop() {
        requested.first { !it }
    }
}
