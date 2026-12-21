package me.matsumo.fanbox.feature.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import io.github.aakira.napier.Napier
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.model.DownloadState.Downloading
import me.matsumo.fanbox.core.model.NotificationConfigs
import me.matsumo.fanbox.core.repository.DownloadPostsRepository
import org.koin.android.ext.android.inject

/** 投稿の取得と保存はリポジトリが担当し、サービスは前面化と進捗通知を担当する。 */
class DownloadPostService : Service() {
    private val repository by inject<DownloadPostsRepository>()
    private val controller by inject<DownloadServiceController>()
    private val manager by lazy { checkNotNull(getSystemService<NotificationManager>()) }
    private val config = NotificationConfigs.download
    private val scope = MainScope()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // 開始直後に全件完了していても、停止要求の確認より先に前面化する。
        val promoted = runCatching { promote() }
            .onFailure { Napier.e(it) { "Failed to promote download service" } }

        scope.coroutineContext.cancelChildren()

        if (promoted.isSuccess) {
            observeQueue(startId)
        } else {
            stopSelfResult(startId)
        }

        return START_NOT_STICKY
    }

    private fun promote() {
        createNotifyChannel()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        val initial = createNotify(repository.downloadState.value as? Downloading)

        ServiceCompat.startForeground(this, config.notifyId, initial, type)
    }

    private fun observeQueue(startId: Int) {
        val updates = scope.launch {
            repository.downloadState
                .filterIsInstance<Downloading>()
                .distinctUntilChangedBy { it.items.key to percent(it) }
                .collect(::updateNotification)
        }

        scope.launch {
            controller.awaitStop()
            updates.cancel()

            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    private fun updateNotification(state: Downloading) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        runCatching { manager.notify(config.notifyId, createNotify(state)) }
            .onFailure { Napier.e(it) { "Failed to update download notification" } }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        scope.coroutineContext.cancelChildren()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun percent(state: Downloading?): Int = ((state?.progress ?: 0f) * 100).toInt()

    private fun createNotify(state: Downloading?): Notification {
        val remaining = repository.reservingPosts.value.size
        val progress = percent(state)

        return NotificationCompat.Builder(this, config.channelId)
            .setSmallIcon(R.drawable.vec_app_icon_foreground)
            .setContentTitle(getString(R.string.post_detail_downloading, remaining))
            .setContentText(state?.items?.title.orEmpty())
            .setSubText("$progress %")
            .setAutoCancel(false)
            .setColorized(true)
            .setProgress(100, progress, false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotifyChannel() {
        if (manager.getNotificationChannel(config.channelId) != null) return

        val channel = NotificationChannel(
            config.channelId,
            getString(R.string.notify_download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notify_download_channel_description)
        }

        manager.createNotificationChannel(channel)
    }
}
