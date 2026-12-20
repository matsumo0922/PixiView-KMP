package me.matsumo.fanbox

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import me.matsumo.fanbox.core.repository.AttachmentDirectory
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.common_close
import me.matsumo.fanbox.core.resources.download_folder_failure
import me.matsumo.fanbox.core.resources.download_folder_settings
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
internal actual fun DownloadFailureDialog(onSettings: () -> Unit, modifier: Modifier) {
    val folder = koinInject<AttachmentDirectory>()
    val hasFailed by folder.failure.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()

    if (hasFailed && lifecycle == Lifecycle.State.RESUMED) {
        AlertDialog(
            modifier = modifier,
            onDismissRequest = folder::acknowledge,
            text = {
                Text(
                    text = stringResource(Res.string.download_folder_failure),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        folder.acknowledge()
                        onSettings()
                    },
                ) {
                    Text(
                        text = stringResource(Res.string.download_folder_settings),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = folder::acknowledge,
                ) {
                    Text(
                        text = stringResource(Res.string.common_close),
                    )
                }
            },
        )
    }
}
