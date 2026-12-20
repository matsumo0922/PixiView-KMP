package me.matsumo.fanbox.feature.setting.directory.items

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.repository.AttachmentDirectory
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.setting_directory_choose_failed
import me.matsumo.fanbox.core.resources.setting_directory_default_folder
import me.matsumo.fanbox.core.resources.setting_directory_photos
import me.matsumo.fanbox.core.resources.setting_directory_reselect_folder
import me.matsumo.fanbox.core.resources.setting_directory_reset_folder
import me.matsumo.fanbox.core.resources.setting_top_file_directory_file
import me.matsumo.fanbox.core.resources.setting_top_file_directory_image
import me.matsumo.fanbox.core.ui.component.SettingTextItem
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

    LazyColumn(modifier) {
        item {
            SettingTextItem(
                modifier = Modifier.fillMaxWidth(),
                title = Res.string.setting_top_file_directory_image,
                description = Res.string.setting_directory_photos,
                isEnabled = false,
            )
        }

        item {
            val description = if (requiresSelection) {
                stringResource(Res.string.setting_directory_reselect_folder)
            } else {
                name ?: stringResource(Res.string.setting_directory_default_folder)
            }

            SettingTextItem(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.setting_top_file_directory_file),
                description = description,
                onClick = {
                    if (!picker.show(host, ::change)) onShowSnackbar(Res.string.setting_directory_choose_failed)
                },
            )
        }

        if (name != null) {
            item {
                SettingTextItem(
                    modifier = Modifier.fillMaxWidth(),
                    title = Res.string.setting_directory_reset_folder,
                    onClick = { change(null) },
                )
            }
        }
    }
}
