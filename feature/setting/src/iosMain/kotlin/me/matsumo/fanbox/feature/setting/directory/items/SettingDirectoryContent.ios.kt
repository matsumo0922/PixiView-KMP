package me.matsumo.fanbox.feature.setting.directory.items

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.repository.DownloadDirectories
import me.matsumo.fanbox.core.repository.DownloadDirectory
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.setting_directory_choose_failed
import me.matsumo.fanbox.core.resources.setting_directory_default_folder
import me.matsumo.fanbox.core.resources.setting_directory_photos
import me.matsumo.fanbox.core.resources.setting_directory_reselect_folder
import me.matsumo.fanbox.core.resources.setting_directory_reset_folder
import me.matsumo.fanbox.core.resources.setting_directory_reset_photos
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
    val directories = koinInject<DownloadDirectories>()
    val picker = remember { FolderPicker() }
    val host = LocalUIViewController.current
    val scope = rememberCoroutineScope()

    fun change(folder: DownloadDirectory, url: NSURL?) {
        scope.launch {
            if (!folder.select(url)) onShowSnackbar(Res.string.setting_directory_choose_failed)
        }
    }

    fun choose(folder: DownloadDirectory) {
        val isShown = picker.show(host) { url -> change(folder, url) }

        if (!isShown) onShowSnackbar(Res.string.setting_directory_choose_failed)
    }

    fun reset(folder: DownloadDirectory) = change(folder, null)

    DisposableEffect(picker) {
        onDispose { picker.clear() }
    }

    LazyColumn(modifier) {
        directoryRows(
            folder = directories.images,
            title = Res.string.setting_top_file_directory_image,
            defaultLabel = Res.string.setting_directory_photos,
            resetLabel = Res.string.setting_directory_reset_photos,
            onChoose = ::choose,
            onReset = ::reset,
        )

        directoryRows(
            folder = directories.files,
            title = Res.string.setting_top_file_directory_file,
            defaultLabel = Res.string.setting_directory_default_folder,
            resetLabel = Res.string.setting_directory_reset_folder,
            onChoose = ::choose,
            onReset = ::reset,
        )
    }
}

private fun LazyListScope.directoryRows(
    folder: DownloadDirectory,
    title: StringResource,
    defaultLabel: StringResource,
    resetLabel: StringResource,
    onChoose: (DownloadDirectory) -> Unit,
    onReset: (DownloadDirectory) -> Unit,
) {
    item {
        val name by folder.displayName.collectAsStateWithLifecycle(initialValue = null)
        val requiresSelection by folder.requiresSelection.collectAsStateWithLifecycle(initialValue = false)

        SettingTextItem(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(title),
            description = if (requiresSelection) {
                stringResource(Res.string.setting_directory_reselect_folder)
            } else {
                name ?: stringResource(defaultLabel)
            },
            onClick = { onChoose(folder) },
        )
    }

    item {
        val name by folder.displayName.collectAsStateWithLifecycle(initialValue = null)

        if (name != null) {
            SettingTextItem(
                modifier = Modifier.fillMaxWidth(),
                title = resetLabel,
                onClick = { onReset(folder) },
            )
        }
    }
}
