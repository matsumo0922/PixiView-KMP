package me.matsumo.fanbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.SimpleAlertContents
import me.matsumo.fanbox.core.repository.DownloadDirectories
import me.matsumo.fanbox.core.repository.InterruptedDownloads
import me.matsumo.fanbox.core.ui.navigation.PixiViewNavigator
import me.matsumo.fanbox.core.ui.view.navigateToSimpleAlertDialog
import org.koin.compose.koinInject

@Composable
internal actual fun DownloadFailureDialog(navigator: PixiViewNavigator, modifier: Modifier) {
    val interrupted = koinInject<InterruptedDownloads>()
    val isPartial by interrupted.partial.collectAsStateWithLifecycle()
    val isInterrupted by interrupted.interrupted.collectAsStateWithLifecycle()
    val folder = koinInject<DownloadDirectories>()
    val hasFailed by folder.failure.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val canPresent = lifecycle == Lifecycle.State.RESUMED && navigator.currentDestination !is Destination.SimpleAlertDialog

    val notice = when {
        isPartial -> SimpleAlertContents.DownloadPartial to interrupted::acknowledge
        isInterrupted -> SimpleAlertContents.DownloadInterrupted to interrupted::acknowledgeInterruption
        hasFailed -> SimpleAlertContents.DownloadFolderFailure to folder::acknowledge
        else -> null
    }

    if (canPresent && notice != null) {
        val (alert, acknowledge) = notice

        LaunchedEffect(navigator, alert) {
            navigator.navigateToSimpleAlertDialog(
                content = alert,
                onClickPositive = {
                    val shouldOpenSettings = alert == SimpleAlertContents.DownloadFolderFailure &&
                        navigator.currentDestination != Destination.SettingDirectory

                    if (shouldOpenSettings) navigator.navigate(Destination.SettingDirectory)
                },
            )
            acknowledge()
        }
    }
}
