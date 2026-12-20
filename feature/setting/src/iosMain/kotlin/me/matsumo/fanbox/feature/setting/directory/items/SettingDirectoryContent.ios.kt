package me.matsumo.fanbox.feature.setting.directory.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.repository.AttachmentDirectory
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.setting_directory_attachments
import me.matsumo.fanbox.core.resources.setting_directory_by_creator
import me.matsumo.fanbox.core.resources.setting_directory_choose_failed
import me.matsumo.fanbox.core.resources.setting_directory_choose_folder
import me.matsumo.fanbox.core.resources.setting_directory_default_folder
import me.matsumo.fanbox.core.resources.setting_directory_photos
import me.matsumo.fanbox.core.resources.setting_directory_reselect_folder
import me.matsumo.fanbox.core.resources.setting_directory_reset_folder
import me.matsumo.fanbox.core.resources.setting_top_file_directory_image
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import platform.Foundation.NSURL

@Composable
internal actual fun SettingDirectoryContent(
    imageDirectory: String,
    fileDirectory: String,
    postDirectory: String,
    onSaveImageDirectory: (String) -> Unit,
    onSaveFileDirectory: (String) -> Unit,
    onSavePostDirectory: (String) -> Unit,
    onShowSnackbar: (StringResource) -> Unit,
    onTerminate: () -> Unit,
    modifier: Modifier,
) {
    val folder = koinInject<AttachmentDirectory>()
    val name by folder.displayName.collectAsStateWithLifecycle(initialValue = null)
    val requiresSelection by folder.requiresSelection.collectAsStateWithLifecycle(initialValue = false)
    val picker = remember { FolderPicker() }
    val host = LocalUIViewController.current
    val scope = rememberCoroutineScope()

    fun change(url: NSURL?) {
        scope.launch {
            if (!folder.select(url)) onShowSnackbar(Res.string.setting_directory_choose_failed)
        }
    }

    DisposableEffect(picker) {
        onDispose { picker.clear() }
    }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = stringResource(Res.string.setting_top_file_directory_image),
                )
            },
            supportingContent = {
                Text(
                    text = stringResource(Res.string.setting_directory_photos),
                )
            },
        )
        HorizontalDivider()
        ListItem(
            headlineContent = {
                Text(
                    text = stringResource(Res.string.setting_directory_attachments),
                )
            },
            supportingContent = {
                Text(
                    text = name ?: stringResource(Res.string.setting_directory_default_folder),
                )
            },
        )
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.setting_directory_by_creator),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (requiresSelection) {
                Text(
                    text = stringResource(Res.string.setting_directory_reselect_folder),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    if (!picker.show(host, ::change)) onShowSnackbar(Res.string.setting_directory_choose_failed)
                },
            ) {
                Text(
                    text = stringResource(Res.string.setting_directory_choose_folder),
                )
            }
            if (name != null) {
                TextButton(
                    onClick = { change(null) },
                ) {
                    Text(
                        text = stringResource(Res.string.setting_directory_reset_folder),
                    )
                }
            }
        }
    }
}
