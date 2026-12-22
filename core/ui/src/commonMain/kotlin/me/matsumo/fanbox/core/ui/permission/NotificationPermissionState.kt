package me.matsumo.fanbox.core.ui.permission

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.matsumo.fanbox.core.logs.logger.visits
import me.matsumo.fanbox.core.ui.navigation.LocalUnlocked

/**
 * 通知を表示できるかと、通知の許可を求める操作。
 *
 * 案内を表示したことと、許可を求めた結果は、案内の種類を表す referrer 付きで Firebase Analytics へ送る。
 */
@Stable
interface NotificationPermissionState {

    /** 通知を表示できるか。Android 12 以下では、端末の設定で通知が有効かを表す。 */
    val isGranted: Boolean

    /** OS の初回照会が完了しているか。 */
    val isResolved: Boolean get() = true

    /** 許可を変更するために OS の設定を開くか。 */
    val opensSettings: Boolean get() = false

    /** 案内を表示したことを記録する。 */
    suspend fun reportPromptShown()

    /**
     * 通知の許可を求める。
     *
     * Android 13 以上で権限のダイアログを出せるときはダイアログを出す。出せないとき、または Android 12 以下では、
     * 端末のアプリの通知の設定画面を開き、アプリに戻った時点の状態を結果とする。
     */
    fun request()
}

/** 通知の権限の状態を保持する。[referrer] は案内の種類（dialog、notify_tab、settings）で、ログに付ける。 */
@Composable
expect fun rememberNotificationPermissionState(referrer: String): NotificationPermissionState

/** 画面の訪問中に案内行が実際に可視になった最初の一回だけを数える。 */
@Composable
fun Modifier.permissionExposure(permission: NotificationPermissionState, screen: String): Modifier {
    val visit by visits.sequence.collectAsStateWithLifecycle()
    var visible by remember { mutableStateOf(false) }
    val ready = visible && LocalUnlocked.current

    LaunchedEffect(visit, ready) {
        if (ready && visits.claimPrompt(screen)) permission.reportPromptShown()
    }

    return onVisibilityChanged(minFractionVisible = 0f) { visible = it }
}
