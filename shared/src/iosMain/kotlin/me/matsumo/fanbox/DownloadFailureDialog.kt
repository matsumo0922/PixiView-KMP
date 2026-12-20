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
import me.matsumo.fanbox.core.repository.AttachmentDirectory
import me.matsumo.fanbox.core.ui.navigation.PixiViewNavigator
import me.matsumo.fanbox.core.ui.view.navigateToSimpleAlertDialog
import org.koin.compose.koinInject

@Composable
internal actual fun DownloadFailureDialog(navigator: PixiViewNavigator, modifier: Modifier) {
    val folder = koinInject<AttachmentDirectory>()
    val hasFailed by folder.failure.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val canPresent = lifecycle == Lifecycle.State.RESUMED && navigator.currentDestination !is Destination.SimpleAlertDialog

    if (canPresent && hasFailed) {
        LaunchedEffect(navigator) {
            navigator.navigateToSimpleAlertDialog(
                content = SimpleAlertContents.DownloadFolderFailure,
                onClickPositive = {
                    if (navigator.currentDestination != Destination.SettingDirectory) navigator.navigate(Destination.SettingDirectory)
                },
            )
            folder.acknowledge()
        }
    }
}
