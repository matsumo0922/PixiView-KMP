package me.matsumo.fanbox.feature.library

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.LibraryMode
import me.matsumo.fanbox.core.repository.SettingRepository
import kotlin.time.Duration.Companion.seconds

class LibraryViewModel(settingRepository: SettingRepository, fanboxRepository: FanboxRepository) : ViewModel() {
    private val account = fanboxRepository.libraryAccount

    val screenState = combine(
        flow = settingRepository.storedSetting,
        flow2 = account.mode,
        transform = ::libraryState,
    ).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(stopTimeout = 5.seconds),
        initialValue = ScreenState.Loading,
    )

    fun resume() {
        viewModelScope.launch { account.resume() }
    }
}

/** ライブラリの表示と、アカウントごとのタブ復元に使う状態。 */
@Stable
data class LibraryUiState(
    val setting: Setting,
    val owner: Long?,
    val simplified: Boolean,
    val discoveryRoot: Boolean,
)

private fun libraryState(setting: Setting, mode: LibraryMode?): ScreenState<LibraryUiState> {
    if (!setting.isTestUser && mode == null) return ScreenState.Loading

    val simplified = setting.isTestUser || mode?.simplified == true
    val discoveryRoot = setting.isTestUser || mode?.discoveryRoot == true

    return ScreenState.Idle(
        data = LibraryUiState(
            setting = setting,
            owner = if (setting.isTestUser) null else mode?.userId?.value,
            simplified = simplified,
            discoveryRoot = discoveryRoot,
        ),
    )
}
