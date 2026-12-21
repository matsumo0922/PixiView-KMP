package me.matsumo.fanbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.repository.SettingRepository
import org.koin.compose.koinInject

@Composable
internal fun ObserveIosAdConsent() {
    val settings: SettingRepository = koinInject()

    LaunchedEffect(settings) {
        observeAdAccess(
            unlocked = iosAppUnlocked,
            storedSetting = settings.storedSetting,
            update = { allowed, privileged ->
                adConsent?.update(
                    unlocked = allowed,
                    privileged = privileged,
                )
            },
        )
    }
}

/** ロック解除が先に完了しても、保存値が届くまでは広告の同意を開始しない。 */
internal suspend fun observeAdAccess(
    unlocked: Flow<Boolean>,
    storedSetting: Flow<Setting>,
    update: (Boolean, Boolean) -> Unit,
) {
    combine(unlocked, storedSetting) { allowed, setting -> allowed to setting.hasPrivilege }
        .distinctUntilChanged()
        .collect { (allowed, privileged) -> update(allowed, privileged) }
}
