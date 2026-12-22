package me.matsumo.fanbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.logger.ForegroundSession
import me.matsumo.fanbox.core.logs.logger.startApplicationLogging
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.feature.service.NewContentCheckScheduler

class MainViewModel(
    settingRepository: SettingRepository,
    private val newContentCheckScheduler: NewContentCheckScheduler,
) : ViewModel() {
    val foregroundSession = ForegroundSession { viewModelScope.startApplicationLogging() }

    val setting = settingRepository.setting

    private val _isAdsSdkInitialized = MutableStateFlow(false)
    val isAdsSdkInitialized = _isAdsSdkInitialized.asStateFlow()

    init {
        // 設定画面での切り替えも、保存された値の変化としてここで受け取る。
        viewModelScope.launch {
            settingRepository.storedSetting
                .map { setting -> NewContentChecks.of(setting) }
                .distinctUntilChanged()
                .collect { checks -> updateNewContentCheck(checks) }
        }
    }

    fun setAdsSdkInitialized() {
        _isAdsSdkInitialized.value = true
    }

    private suspend fun updateNewContentCheck(checks: NewContentChecks) {
        suspendRunCatching {
            newContentCheckScheduler.update(checks.isPostCheckEnabled, checks.isMessageCheckEnabled)
        }.onFailure { failure ->
            Napier.w(failure) { "Failed to update the new content check. checks=$checks" }
        }
    }
}

/** 定期実行で、新着投稿・新着メッセージの確認をそれぞれ行うか。 */
private data class NewContentChecks(
    val isPostCheckEnabled: Boolean,
    val isMessageCheckEnabled: Boolean,
) {
    companion object {
        /** [setting] の通知の設定から決める。テストユーザーは、どちらの確認も行わない。 */
        fun of(setting: Setting) = NewContentChecks(
            isPostCheckEnabled = setting.isNewPostNotificationEnabled && !setting.isTestUser,
            isMessageCheckEnabled = setting.isNewMessageNotificationEnabled && !setting.isTestUser,
        )
    }
}
