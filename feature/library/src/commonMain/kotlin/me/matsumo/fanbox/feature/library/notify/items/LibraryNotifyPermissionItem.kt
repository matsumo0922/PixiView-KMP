package me.matsumo.fanbox.feature.library.notify.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.ios_notification_explanation
import me.matsumo.fanbox.core.resources.ios_notification_settings
import me.matsumo.fanbox.core.resources.notification_permission_request_button
import me.matsumo.fanbox.core.resources.notification_permission_request_message
import me.matsumo.fanbox.core.resources.notification_permission_request_title
import me.matsumo.fanbox.core.ui.extensition.Platform
import me.matsumo.fanbox.core.ui.extensition.currentPlatform
import me.matsumo.fanbox.core.ui.theme.bold
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LibraryNotifyPermissionItem(
    onClickRequest: () -> Unit,
    opensSettings: Boolean,
    modifier: Modifier = Modifier,
) {
    val explanation = if (currentPlatform == Platform.Android) {
        Res.string.notification_permission_request_message
    } else {
        Res.string.ios_notification_explanation
    }
    val action = if (opensSettings) Res.string.ios_notification_settings else Res.string.notification_permission_request_button

    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(Res.string.notification_permission_request_title),
            style = MaterialTheme.typography.titleMedium.bold(),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Text(
            text = stringResource(explanation),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Button(
            modifier = Modifier.padding(top = 8.dp),
            onClick = onClickRequest,
        ) {
            Text(
                text = stringResource(action),
            )
        }
    }
}
