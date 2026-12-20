package me.matsumo.fanbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.model.Flag
import me.matsumo.fanbox.core.repository.FlagRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.ios_notification_explanation
import me.matsumo.fanbox.core.resources.notification_permission_request_button
import me.matsumo.fanbox.core.resources.notification_permission_request_title
import me.matsumo.fanbox.core.ui.permission.NotificationPermissionState
import me.matsumo.fanbox.core.ui.permission.rememberNotificationPermissionState
import org.koin.compose.koinInject

/** ログイン後に一度だけ選択する。許可を拒否した利用者は通知タブや設定から再開できる。 */
private object StartupPrompt {
    var checked = false
    var visible by mutableStateOf(false)

    suspend fun select(permission: NotificationPermissionState, flags: FlagRepository) {
        if (checked) return

        val undecided = !permission.isGranted && !permission.opensSettings
        val show = undecided && flags.getFlag(Flag.SHOULD_REQUEST_NOTIFICATION_PERMISSION, true)

        checked = true
        visible = show

        if (show) permission.reportPromptShown()
    }
}

@Composable
internal fun RequestIosNotificationPermission() {
    val permission = rememberNotificationPermissionState(
        referrer = "dialog",
    )
    val flags: FlagRepository = koinInject()
    val unlocked by iosAppUnlocked.collectAsState()
    val settings: SettingRepository = koinInject()
    val setting by settings.setting.collectAsState()
    val canPrompt = unlocked && adPromptComplete.value
    val scope = rememberCoroutineScope()

    LaunchedEffect(unlocked, setting.hasPrivilege) {
        adConsent?.update(
            unlocked = unlocked,
            privileged = setting.hasPrivilege,
        )
    }

    LaunchedEffect(Unit) { NotificationRuntime.login() }

    LaunchedEffect(canPrompt, permission.isResolved) {
        if (canPrompt && permission.isResolved) StartupPrompt.select(permission, flags)
    }

    if (canPrompt && StartupPrompt.visible) {
        RequestPermissionDialog(
            title = Res.string.notification_permission_request_title,
            message = Res.string.ios_notification_explanation,
            requestButton = Res.string.notification_permission_request_button,
            onRequestClick = {
                StartupPrompt.visible = false
                permission.request()
            },
            onCancelClick = { checked ->
                if (checked) {
                    scope.launch { flags.setFlag(Flag.SHOULD_REQUEST_NOTIFICATION_PERMISSION, false) }
                }

                StartupPrompt.visible = false
            },
            onDismissRequest = { StartupPrompt.visible = false },
        )
    }
}
