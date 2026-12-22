package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import me.matsumo.fanbox.core.datastore.SettingDataStore
import me.matsumo.fanbox.core.model.BillingPlusStatus
import me.matsumo.fanbox.core.model.DownloadFileType
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.SettingPlusStatusUpdate
import me.matsumo.fanbox.core.model.ThemeColorConfig
import me.matsumo.fanbox.core.model.ThemeConfig

// 設定項目ごとの型付き操作を同じ Repository の契約にまとめる。
@Suppress("TooManyFunctions")
interface SettingRepository {

    val setting: StateFlow<Setting>

    /** 保存済みの [Setting] を、保存されるたびに流す。[setting] と違い、読み込み前の [Setting.default] を流さない。 */
    val storedSetting: Flow<Setting>
    val updatePlusMode: Flow<Boolean>

    /** 初回の ID 発行と保存が完了した設定だけを通知する。 */
    val analyticsSettings: Flow<Setting>

    suspend fun setAgreedPrivacyPolicy(isAgreed: Boolean)
    suspend fun setAgreedTermsOfService(isAgreed: Boolean)
    suspend fun setThemeConfig(themeConfig: ThemeConfig)
    suspend fun setThemeColorConfig(themeColorConfig: ThemeColorConfig)
    suspend fun setTranslateLanguage(code: String)
    suspend fun setDownloadFileType(downloadFileType: DownloadFileType)
    suspend fun setImageSaveDirectory(directory: String)
    suspend fun setFileSaveDirectory(directory: String)
    suspend fun setPostSaveDirectory(directory: String)
    suspend fun setFirstLaunchTime(time: Long)
    suspend fun setUseDynamicColor(useDynamicColor: Boolean)
    suspend fun loadAppLock(): Boolean
    suspend fun setUseAppLock(isAppLock: Boolean)
    suspend fun setUseGridMode(isGridMode: Boolean)
    suspend fun setUseInfinityPostDetail(isInfinityPostDetail: Boolean)
    suspend fun setFollowTabDefaultHome(
        isFollowTabDefaultHome: Boolean,
        isDefault: Boolean = false,
    )
    suspend fun setHideAdultContents(isHideAdultContents: Boolean)
    suspend fun setOverrideAdultContents(isOverrideAdultContents: Boolean)
    suspend fun setAutoImagePreview(isAutoImagePreview: Boolean)
    suspend fun setNewPostNotificationEnabled(isEnabled: Boolean)
    suspend fun setNewMessageNotificationEnabled(isEnabled: Boolean)
    suspend fun setHideAdultContentsInNotification(isHide: Boolean)
    suspend fun setTestUser(isTestUser: Boolean)
    suspend fun setHideRestricted(isHideRestricted: Boolean)
    suspend fun setDeveloperMode(isDeveloperMode: Boolean)
    suspend fun setPlusStatus(plusStatus: BillingPlusStatus)
    suspend fun recordBillingRetentionPromptShown(shownAtMillis: Long, unsubscribeDetectedAtMillis: Long?)
}

class SettingRepositoryImpl(private val settingDataStore: SettingDataStore) : SettingRepository {

    private val _updatePlusMode = Channel<Boolean>(Channel.BUFFERED)

    override val updatePlusMode: Flow<Boolean> = _updatePlusMode.receiveAsFlow()

    override val setting: StateFlow<Setting> = settingDataStore.setting

    override val storedSetting: Flow<Setting> = settingDataStore.storedSetting

    override val analyticsSettings = storedSetting
        .map(settingDataStore::withPixiViewId)
        .distinctUntilChanged()

    override suspend fun setAgreedPrivacyPolicy(isAgreed: Boolean) {
        settingDataStore.setAgreedPrivacyPolicy(isAgreed)
    }

    override suspend fun setAgreedTermsOfService(isAgreed: Boolean) {
        settingDataStore.setAgreedTermsOfService(isAgreed)
    }

    override suspend fun setThemeConfig(themeConfig: ThemeConfig) {
        settingDataStore.setThemeConfig(themeConfig)
    }

    override suspend fun setThemeColorConfig(themeColorConfig: ThemeColorConfig) {
        settingDataStore.setThemeColorConfig(themeColorConfig)
    }

    override suspend fun setTranslateLanguage(code: String) {
        settingDataStore.setTranslateLanguage(code)
    }

    override suspend fun setDownloadFileType(downloadFileType: DownloadFileType) {
        settingDataStore.setDownloadFileType(downloadFileType)
    }

    override suspend fun setImageSaveDirectory(directory: String) {
        settingDataStore.setImageSaveDirectory(directory)
    }

    override suspend fun setFileSaveDirectory(directory: String) {
        settingDataStore.setFileSaveDirectory(directory)
    }

    override suspend fun setPostSaveDirectory(directory: String) {
        settingDataStore.setPostSaveDirectory(directory)
    }

    override suspend fun setFirstLaunchTime(time: Long) {
        settingDataStore.setFirstLaunchTime(time)
    }

    override suspend fun loadAppLock(): Boolean = settingDataStore.loadAppLock()

    override suspend fun setUseAppLock(isAppLock: Boolean) {
        settingDataStore.setUseAppLock(isAppLock)
    }

    override suspend fun setUseInfinityPostDetail(isInfinityPostDetail: Boolean) {
        settingDataStore.setUseInfinityPostDetail(isInfinityPostDetail)
    }

    override suspend fun setFollowTabDefaultHome(
        isFollowTabDefaultHome: Boolean,
        isDefault: Boolean,
    ) {
        settingDataStore.setFollowTabDefaultHome(
            isFollowTabDefaultHome = isFollowTabDefaultHome,
            isDefault = isDefault,
        )
    }

    override suspend fun setHideAdultContents(isHideAdultContents: Boolean) {
        settingDataStore.setHideAdultContents(isHideAdultContents)
    }

    override suspend fun setOverrideAdultContents(isOverrideAdultContents: Boolean) {
        settingDataStore.setOverrideAdultContents(isOverrideAdultContents)
    }

    override suspend fun setAutoImagePreview(isAutoImagePreview: Boolean) {
        settingDataStore.setAutoImagePreview(isAutoImagePreview)
    }

    override suspend fun setNewPostNotificationEnabled(isEnabled: Boolean) {
        settingDataStore.setNewPostNotificationEnabled(isEnabled)
    }

    override suspend fun setNewMessageNotificationEnabled(isEnabled: Boolean) {
        settingDataStore.setNewMessageNotificationEnabled(isEnabled)
    }

    override suspend fun setHideAdultContentsInNotification(isHide: Boolean) {
        settingDataStore.setHideAdultContentsInNotification(isHide)
    }

    override suspend fun setTestUser(isTestUser: Boolean) {
        settingDataStore.setTestUser(isTestUser)
    }

    override suspend fun setHideRestricted(isHideRestricted: Boolean) {
        settingDataStore.setHideRestricted(isHideRestricted)
    }

    override suspend fun setUseGridMode(isGridMode: Boolean) {
        settingDataStore.setUseGridMode(isGridMode)
    }

    override suspend fun setDeveloperMode(isDeveloperMode: Boolean) {
        settingDataStore.setDeveloperMode(isDeveloperMode)
    }

    override suspend fun setUseDynamicColor(useDynamicColor: Boolean) {
        settingDataStore.setUseDynamicColor(useDynamicColor)
    }

    override suspend fun setPlusStatus(plusStatus: BillingPlusStatus) {
        val currentSetting = setting.first()
        val plusStatusUpdate = SettingPlusStatusUpdate.from(
            currentSetting = currentSetting,
            plusStatus = plusStatus,
        )

        if (plusStatusUpdate.hasChanged) {
            settingDataStore.setPlusStatus(plusStatusUpdate)
        }

        if (plusStatusUpdate.isPlusModeChanged) {
            _updatePlusMode.send(plusStatusUpdate.isPlusMode)

            if (!plusStatusUpdate.isPlusMode) {
                setUseDynamicColor(false)
                setUseAppLock(false)
                setHideRestricted(false)
                setUseGridMode(false)
                setUseInfinityPostDetail(false)
                setAutoImagePreview(false)
            }
        }
    }

    override suspend fun recordBillingRetentionPromptShown(shownAtMillis: Long, unsubscribeDetectedAtMillis: Long?) {
        settingDataStore.recordBillingRetentionPromptShown(
            shownAtMillis = shownAtMillis,
            unsubscribeDetectedAtMillis = unsubscribeDetectedAtMillis,
        )
    }
}
