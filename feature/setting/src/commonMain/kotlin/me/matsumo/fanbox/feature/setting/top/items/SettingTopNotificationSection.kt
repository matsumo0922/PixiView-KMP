package me.matsumo.fanbox.feature.setting.top.items

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.ios_notification_explanation
import me.matsumo.fanbox.core.resources.ios_notification_settings
import me.matsumo.fanbox.core.resources.notification_permission_request_button
import me.matsumo.fanbox.core.resources.setting_top_notification
import me.matsumo.fanbox.core.resources.setting_top_notification_hide_adult_contents
import me.matsumo.fanbox.core.resources.setting_top_notification_hide_adult_contents_description
import me.matsumo.fanbox.core.resources.setting_top_notification_new_message
import me.matsumo.fanbox.core.resources.setting_top_notification_new_message_description
import me.matsumo.fanbox.core.resources.setting_top_notification_new_post
import me.matsumo.fanbox.core.resources.setting_top_notification_new_post_description
import me.matsumo.fanbox.core.ui.component.SettingSwitchItem
import me.matsumo.fanbox.core.ui.component.SettingTextItem
import me.matsumo.fanbox.core.ui.extensition.Platform
import me.matsumo.fanbox.core.ui.extensition.currentPlatform
import me.matsumo.fanbox.core.ui.permission.PermissionPromptExposure
import me.matsumo.fanbox.core.ui.permission.rememberNotificationPermissionState

@Composable
internal fun SettingTopNotificationSection(
    setting: Setting,
    onClickNewPostNotification: (Boolean) -> Unit,
    onClickNewMessageNotification: (Boolean) -> Unit,
    onClickHideAdultContentsInNotification: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        SettingTopTitleItem(
            modifier = Modifier.fillMaxWidth(),
            text = Res.string.setting_top_notification,
        )

        if (currentPlatform != Platform.Android) {
            PermissionItem(
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SettingSwitchItem(
            modifier = Modifier.fillMaxWidth(),
            title = Res.string.setting_top_notification_new_post,
            description = Res.string.setting_top_notification_new_post_description,
            value = setting.isNewPostNotificationEnabled,
            onValueChange = onClickNewPostNotification,
        )

        SettingSwitchItem(
            modifier = Modifier.fillMaxWidth(),
            title = Res.string.setting_top_notification_new_message,
            description = Res.string.setting_top_notification_new_message_description,
            value = setting.isNewMessageNotificationEnabled,
            onValueChange = onClickNewMessageNotification,
        )

        SettingSwitchItem(
            modifier = Modifier.fillMaxWidth(),
            title = Res.string.setting_top_notification_hide_adult_contents,
            description = Res.string.setting_top_notification_hide_adult_contents_description,
            value = setting.isHideAdultContentsInNotification,
            onValueChange = onClickHideAdultContentsInNotification,
        )
    }
}

@Composable
private fun PermissionItem(modifier: Modifier = Modifier) {
    val permission = rememberNotificationPermissionState(
        referrer = "settings",
    )

    if (permission.isResolved && !permission.isGranted) {
        var visible by remember { mutableStateOf(false) }

        PermissionPromptExposure(
            permission = permission,
            screen = "SettingTop",
            visible = visible,
        )

        SettingTextItem(
            modifier = modifier.onVisibilityChanged(minFractionVisible = 0f) { visible = it },
            title = if (permission.opensSettings) Res.string.ios_notification_settings else Res.string.notification_permission_request_button,
            description = Res.string.ios_notification_explanation,
            onClick = permission::request,
        )
    }
}
