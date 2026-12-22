package me.matsumo.fanbox.feature.library.discovery

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.category.DiscoveryLog
import me.matsumo.fanbox.core.logs.logger.discoveryResult
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fanbox.core.model.toScreenStateError
import me.matsumo.fanbox.core.model.updateWhenIdle
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.error_no_data_discovery

class LibraryDiscoveryViewModel(private val settingRepository: SettingRepository, private val fanboxRepository: FanboxRepository) : ViewModel() {

    private val _screenState = MutableStateFlow<ScreenState<LibraryDiscoveryUiState>>(ScreenState.Loading)
    val screenState = _screenState.asStateFlow()

    /** userId ごとの最後に分かったフォロー状態。 */
    val followStates = fanboxRepository.followStates

    init {
        viewModelScope.launch {
            settingRepository.setting.collectLatest { userData ->
                _screenState.updateWhenIdle {
                    it.copy(setting = userData)
                }
            }
        }
    }

    fun fetch() {
        viewModelScope.launch {
            _screenState.value = ScreenState.Loading
            _screenState.value = suspendRunCatching {
                loadCreators()
            }.fold(
                onSuccess = { ScreenState.Idle(it) },
                onFailure = {
                    it.toScreenStateError(fallbackMessage = Res.string.error_no_data_discovery)
                },
            )
        }
    }

    private suspend fun loadCreators(): LibraryDiscoveryUiState {
        val simplified = fanboxRepository.libraryAccount.mode.value?.simplified == true
        val following = suspendRunCatching { fanboxRepository.getFollowingCreators() }
        val recommended = suspendRunCatching { fanboxRepository.getRecommendedCreators() }
        val pixiv = suspendRunCatching { fanboxRepository.getFollowingPixivCreators() }
        val failed = following.isFailure || recommended.isFailure || pixiv.isFailure

        DiscoveryLog.results(
            type = if (simplified) "simplified" else "normal",
            result = discoveryResult(listOf(following, recommended, pixiv)),
        ).send()

        return LibraryDiscoveryUiState(
            setting = settingRepository.setting.first(),
            followingCreators = following.getOrNull().orEmpty().shuffled(),
            recommendedCreators = recommended.getOrNull().orEmpty(),
            followingPixivCreators = pixiv.getOrNull().orEmpty(),
            failed = failed,
        )
    }

    fun follow(creatorUserId: UserId) {
        viewModelScope.launch {
            suspendRunCatching { fanboxRepository.followCreator(creatorUserId) }
        }
    }

    fun unfollow(creatorUserId: UserId) {
        viewModelScope.launch {
            suspendRunCatching { fanboxRepository.unfollowCreator(creatorUserId) }
        }
    }
}

/** 発見に表示できる一覧と、再試行が必要な取得失敗の有無。 */
@Stable
data class LibraryDiscoveryUiState(
    val setting: Setting,
    val followingCreators: List<CreatorDetail>,
    val recommendedCreators: List<CreatorDetail>,
    val followingPixivCreators: List<CreatorDetail>,
    val failed: Boolean,
)
