package me.matsumo.fanbox.core.ui.permission

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.logs.category.NotificationsLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.analyticsProfile
import me.matsumo.fanbox.core.logs.logger.send

@Composable
actual fun rememberNotificationPermissionState(referrer: String): NotificationPermissionState = remember(referrer) {
    IosPermissionState(referrer)
}

/** ダイアログの破棄後も、要求に対する OS の回答を一度だけ記録する。 */
object IosNotificationPermission {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pending: String? = null
    private var launched = false
    var requestAuthorization: (() -> Unit)? = null
    var granted by mutableStateOf<Boolean?>(null)
        private set
    var denied by mutableStateOf(false)
        private set

    fun update(allowed: Boolean, refused: Boolean) {
        analyticsProfile.permission(allowed)
        granted = allowed
        denied = refused
    }

    fun request(referrer: String) {
        val request = requestAuthorization ?: return

        if (pending != null) return

        pending = referrer
        request()
    }

    fun requested(settings: Boolean) {
        val referrer = pending ?: return

        launched = true
        NotificationsLog.permissionRequested(
            referrer = referrer,
            type = if (settings) "settings" else "dialog",
        ).send()
    }

    fun complete() {
        val referrer = pending ?: return
        val success = granted == true

        pending = null
        if (!launched) return

        launched = false
        scope.launch {
            LogConfigurator.isConfigured.first { it }
            NotificationsLog.permissionResult(referrer, success).send()
        }
    }
}

/** 画面ごとに案内の表示場所を保持する。 */
@Stable
private class IosPermissionState(private val referrer: String) : NotificationPermissionState {
    override val isGranted get() = IosNotificationPermission.granted == true
    override val isResolved get() = IosNotificationPermission.granted != null
    override val opensSettings get() = IosNotificationPermission.denied

    override suspend fun reportPromptShown() {
        LogConfigurator.isConfigured.first { it }
        NotificationsLog.permissionPromptShown(referrer).send()
    }

    override fun request() = IosNotificationPermission.request(referrer)
}
