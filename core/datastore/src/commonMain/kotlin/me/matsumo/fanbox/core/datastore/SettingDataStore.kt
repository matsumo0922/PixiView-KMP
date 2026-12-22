package me.matsumo.fanbox.core.datastore

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import me.matsumo.fanbox.core.logs.category.SettingsLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.DownloadFileType
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.SettingPlusStatusUpdate
import me.matsumo.fanbox.core.model.ThemeColorConfig
import me.matsumo.fanbox.core.model.ThemeConfig
import kotlin.reflect.KProperty1
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

/** アプリ設定を読み出し、項目ごとの型付き setter で更新する。 */
// 同じ設定データへ読み書きする型付き setter を1つの DataStore にまとめる。
@Suppress("TooManyFunctions")
class SettingDataStore(
    preferenceHelper: PreferenceHelper,
    private val formatter: Json,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val pendingKey = booleanPreferencesKey(Setting::onboardingPending.name)
    private val libraryPreference by lazy { preferenceHelper.create(PreferencesName.LIBRARY_MODE) }
    private val settingPreference = preferenceHelper.create(PreferencesName.APP_SETTINGS)

    /** 保存済みの [Setting] を、保存されるたびに流す。[setting] と違い、読み込み前の [Setting.default] を流さない。 */
    val storedSetting: Flow<Setting> = settingPreference.data.map {
        it.deserialize(formatter, Setting.serializer(), Setting.default())
    }

    /** 設定の破損を通知 ON や成人向けの表示許可として扱わず、確認を中断できるよう例外を伝える。 */
    val notificationSettings: Flow<Setting> = settingPreference.data.map {
        it.deserializeStrict(
            formatter = formatter,
            serializer = Setting.serializer(),
            defaultValue = Setting.default(),
        )
    }

    val setting = storedSetting.stateIn(
        scope = CoroutineScope(ioDispatcher),
        started = SharingStarted.WhileSubscribed(stopTimeout = 1.seconds),
        initialValue = Setting.default(),
    )

    /** 他の設定のデコード失敗でロックを解除しないよう、このキーだけを保存先から読む。 */
    suspend fun loadAppLock(): Boolean {
        val key = booleanPreferencesKey(Setting::isUseAppLock.name)

        return settingPreference.data.first()[key] ?: false
    }

    /**
     * 保存済みの [Setting] を読む。
     *
     * [setting] は購読がある間だけ流れるため、購読が始まる前に読むと保存済みの値ではなく
     * [Setting.default] が返る。生成直後に同期的な判断へ使う値はこちらから読む。
     */
    suspend fun loadStoredSetting(): Setting = withContext(ioDispatcher) {
        storedSetting.first()
    }

    /** 画面と新着確認の初回起動が重なっても、同じ ID を使用する。ID は設定変更イベントに含めない。 */
    suspend fun withPixiViewId(setting: Setting): Setting {
        if (setting.pixiViewId.isNotBlank()) return setting

        val key = stringPreferencesKey(Setting::pixiViewId.name)
        val stored = settingPreference.edit { preferences ->
            if (preferences[key].isNullOrBlank()) {
                preferences[key] = Uuid.random().toString()
                val firstLaunch = preferences[longPreferencesKey(Setting::firstLaunchTime.name)] ?: -1L

                if (firstLaunch < 0L) preferences[pendingKey] = true
            }
        }
        val id = checkNotNull(stored[key])

        return setting.copy(
            pixiViewId = id,
            onboardingPending = stored[pendingKey] == true,
        )
    }

    /** ID 発行時に追加したフラグだけを消費する。既存 ID での更新と再認証は対象外。 */
    suspend fun completeOnboarding(): Boolean {
        var completed = false

        settingPreference.edit {
            completed = it[pendingKey] == true
            if (completed) it.remove(pendingKey)
        }

        return completed
    }

    private fun directoryState(directory: String) = if (directory.isBlank()) "unset" else "set"

    suspend fun setAgreedPrivacyPolicy(isAgreed: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isAgreedPrivacyPolicy == isAgreed) return@withContext

        SettingsLog.update(
            propertyName = "isAgreedPrivacyPolicy",
            oldValue = setting.first().isAgreedPrivacyPolicy.toString(),
            newValue = isAgreed.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isAgreedPrivacyPolicy.name)] = isAgreed
        }
    }

    suspend fun setAgreedTermsOfService(isAgreed: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isAgreedTermsOfService == isAgreed) return@withContext

        SettingsLog.update(
            propertyName = "isAgreedTermsOfService",
            oldValue = setting.first().isAgreedTermsOfService.toString(),
            newValue = isAgreed.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isAgreedTermsOfService.name)] = isAgreed
        }
    }

    suspend fun setThemeConfig(themeConfig: ThemeConfig) = withContext(ioDispatcher) {
        if (setting.first().themeConfig == themeConfig) return@withContext

        SettingsLog.update(
            propertyName = "themeConfig",
            oldValue = setting.first().themeConfig.name,
            newValue = themeConfig.name,
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::themeConfig.name)] = themeConfig.name
        }
    }

    suspend fun setThemeColorConfig(themeColorConfig: ThemeColorConfig) = withContext(ioDispatcher) {
        if (setting.first().themeColorConfig == themeColorConfig) return@withContext

        SettingsLog.update(
            propertyName = "themeColorConfig",
            oldValue = setting.first().themeColorConfig.name,
            newValue = themeColorConfig.name,
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::themeColorConfig.name)] = themeColorConfig.name
        }
    }

    suspend fun setTranslateLanguage(code: String) = withContext(ioDispatcher) {
        if (setting.first().translateLanguage == code) return@withContext

        SettingsLog.update(
            propertyName = "translateLanguage",
            oldValue = setting.first().translateLanguage,
            newValue = code,
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::translateLanguage.name)] = code
        }
    }

    suspend fun setDownloadFileType(downloadFileType: DownloadFileType) = withContext(ioDispatcher) {
        if (setting.first().downloadFileType == downloadFileType) return@withContext

        SettingsLog.update(
            propertyName = "downloadFileType",
            oldValue = setting.first().downloadFileType.name,
            newValue = downloadFileType.name,
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::downloadFileType.name)] = downloadFileType.name
        }
    }

    suspend fun setImageSaveDirectory(directory: String) = withContext(ioDispatcher) {
        if (setting.first().imageSaveDirectory == directory) return@withContext

        SettingsLog.update(
            propertyName = "imageSaveDirectory",
            oldValue = directoryState(setting.first().imageSaveDirectory),
            newValue = directoryState(directory),
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::imageSaveDirectory.name)] = directory
        }
    }

    suspend fun setFileSaveDirectory(directory: String) = withContext(ioDispatcher) {
        if (setting.first().fileSaveDirectory == directory) return@withContext

        SettingsLog.update(
            propertyName = "fileSaveDirectory",
            oldValue = directoryState(setting.first().fileSaveDirectory),
            newValue = directoryState(directory),
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::fileSaveDirectory.name)] = directory
        }
    }

    suspend fun setPostSaveDirectory(directory: String) = withContext(ioDispatcher) {
        if (setting.first().postSaveDirectory == directory) return@withContext

        SettingsLog.update(
            propertyName = "postSaveDirectory",
            oldValue = directoryState(setting.first().postSaveDirectory),
            newValue = directoryState(directory),
        ).send()

        settingPreference.edit {
            it[stringPreferencesKey(Setting::postSaveDirectory.name)] = directory
        }
    }

    suspend fun setFirstLaunchTime(time: Long) = withContext(ioDispatcher) {
        if (setting.first().firstLaunchTime == time) return@withContext

        SettingsLog.update(
            propertyName = "firstLaunchTime",
            oldValue = setting.first().firstLaunchTime.toString(),
            newValue = time.toString(),
        ).send()

        settingPreference.edit {
            val key = longPreferencesKey(Setting::firstLaunchTime.name)
            val firstRecord = it[key] == null && it[stringPreferencesKey(Setting::pixiViewId.name)].isNullOrBlank()

            if (firstRecord) it[pendingKey] = true
            it[key] = time
        }
    }

    suspend fun setUseDynamicColor(useDynamicColor: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isUseDynamicColor == useDynamicColor) return@withContext

        SettingsLog.update(
            propertyName = "isUseDynamicColor",
            oldValue = setting.first().isUseDynamicColor.toString(),
            newValue = useDynamicColor.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isUseDynamicColor.name)] = useDynamicColor
        }
    }

    suspend fun setUseAppLock(isAppLock: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isUseAppLock == isAppLock) return@withContext

        SettingsLog.update(
            propertyName = "isUseAppLock",
            oldValue = setting.first().isUseAppLock.toString(),
            newValue = isAppLock.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isUseAppLock.name)] = isAppLock
        }
    }

    suspend fun setUseGridMode(isGridMode: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isUseGridMode == isGridMode) return@withContext

        SettingsLog.update(
            propertyName = "isUseGridMode",
            oldValue = setting.first().isUseGridMode.toString(),
            newValue = isGridMode.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isUseGridMode.name)] = isGridMode
        }
    }

    suspend fun setUseInfinityPostDetail(isUseInfinityPostDetail: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isUseInfinityPostDetail == isUseInfinityPostDetail) return@withContext

        SettingsLog.update(
            propertyName = "isUseInfinityPostDetail",
            oldValue = setting.first().isUseInfinityPostDetail.toString(),
            newValue = isUseInfinityPostDetail.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isUseInfinityPostDetail.name)] = isUseInfinityPostDetail
        }
    }

    suspend fun setFollowTabDefaultHome(isFollowTabDefaultHome: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isDefaultFollowTabInHome == isFollowTabDefaultHome) return@withContext

        SettingsLog.update(
            propertyName = "isDefaultFollowTabInHome",
            oldValue = setting.first().isDefaultFollowTabInHome.toString(),
            newValue = isFollowTabDefaultHome.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isDefaultFollowTabInHome.name)] = isFollowTabDefaultHome
        }
    }

    suspend fun setHideAdultContents(isHideAdultContents: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isHideAdultContents == isHideAdultContents) return@withContext

        SettingsLog.update(
            propertyName = "isHideAdultContents",
            oldValue = setting.first().isHideAdultContents.toString(),
            newValue = isHideAdultContents.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isHideAdultContents.name)] = isHideAdultContents
        }
    }

    suspend fun setOverrideAdultContents(isOverrideAdultContents: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isOverrideAdultContents == isOverrideAdultContents) return@withContext

        SettingsLog.update(
            propertyName = "isOverrideAdultContents",
            oldValue = setting.first().isOverrideAdultContents.toString(),
            newValue = isOverrideAdultContents.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isOverrideAdultContents.name)] = isOverrideAdultContents
        }
    }

    suspend fun setAutoImagePreview(isAutoImagePreview: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isAutoImagePreview == isAutoImagePreview) return@withContext

        SettingsLog.update(
            propertyName = "isAutoImagePreview",
            oldValue = setting.first().isAutoImagePreview.toString(),
            newValue = isAutoImagePreview.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isAutoImagePreview.name)] = isAutoImagePreview
        }
    }

    suspend fun setNewPostNotificationEnabled(isEnabled: Boolean) = setBooleanSetting(Setting::isNewPostNotificationEnabled, isEnabled)

    suspend fun setNewMessageNotificationEnabled(isEnabled: Boolean) = setBooleanSetting(Setting::isNewMessageNotificationEnabled, isEnabled)

    suspend fun setHideAdultContentsInNotification(isHide: Boolean) = setBooleanSetting(Setting::isHideAdultContentsInNotification, isHide)

    private suspend fun setBooleanSetting(property: KProperty1<Setting, Boolean>, value: Boolean) = withContext(ioDispatcher) {
        val oldValue = property.get(setting.first())

        if (oldValue == value) return@withContext

        SettingsLog.update(
            propertyName = property.name,
            oldValue = oldValue.toString(),
            newValue = value.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(property.name)] = value
        }
    }

    /** userId と簡易表示の確定値を一組で読み出す。片方でも欠けていれば保存値なしとする。 */
    suspend fun loadLibraryMode(): Pair<Long, Boolean>? {
        val preferences = libraryPreference.data.first()
        val owner = preferences[longPreferencesKey("owner")] ?: return null
        val mode = preferences[booleanPreferencesKey("simplified")] ?: return null

        return owner to mode
    }

    /** userId と簡易表示の確定値を一組で保存する。片方でも null なら両方を削除する。 */
    suspend fun saveLibraryMode(userId: Long?, simplified: Boolean?) {
        libraryPreference.edit {
            it.clear()

            if (userId != null && simplified != null) {
                it[longPreferencesKey("owner")] = userId
                it[booleanPreferencesKey("simplified")] = simplified
            }
        }
    }

    suspend fun setTestUser(isTestUser: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isTestUser == isTestUser) return@withContext

        SettingsLog.update(
            propertyName = "isTestUser",
            oldValue = setting.first().isTestUser.toString(),
            newValue = isTestUser.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isTestUser.name)] = isTestUser
        }
    }

    suspend fun setHideRestricted(isHideRestricted: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isHideRestricted == isHideRestricted) return@withContext

        SettingsLog.update(
            propertyName = "isHideRestricted",
            oldValue = setting.first().isHideRestricted.toString(),
            newValue = isHideRestricted.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isHideRestricted.name)] = isHideRestricted
        }
    }

    suspend fun setDeveloperMode(isDeveloperMode: Boolean) = withContext(ioDispatcher) {
        if (setting.first().isDeveloperMode == isDeveloperMode) return@withContext

        SettingsLog.update(
            propertyName = "isDeveloperMode",
            oldValue = setting.first().isDeveloperMode.toString(),
            newValue = isDeveloperMode.toString(),
        ).send()

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isDeveloperMode.name)] = isDeveloperMode
        }
    }

    suspend fun setPlusStatus(plusStatusUpdate: SettingPlusStatusUpdate) = withContext(ioDispatcher) {
        val currentSetting = setting.first()

        if (!plusStatusUpdate.hasChanged) return@withContext

        if (plusStatusUpdate.isPlusModeChanged) {
            SettingsLog.update(
                propertyName = "isPlusMode",
                oldValue = currentSetting.isPlusMode.toString(),
                newValue = plusStatusUpdate.isPlusMode.toString(),
            ).send()
        }

        if (plusStatusUpdate.isPlusTrialChanged) {
            SettingsLog.update(
                propertyName = "isPlusTrial",
                oldValue = currentSetting.isPlusTrial.toString(),
                newValue = plusStatusUpdate.isPlusTrial.toString(),
            ).send()
        }

        if (plusStatusUpdate.isPlusSubscriptionSetToCancelChanged) {
            SettingsLog.update(
                propertyName = "isPlusSubscriptionSetToCancel",
                oldValue = currentSetting.isPlusSubscriptionSetToCancel.toString(),
                newValue = plusStatusUpdate.isPlusSubscriptionSetToCancel.toString(),
            ).send()
        }

        if (plusStatusUpdate.plusUnsubscribeDetectedAtMillisChanged) {
            SettingsLog.update(
                propertyName = "plusUnsubscribeDetectedAtMillis",
                oldValue = currentSetting.plusUnsubscribeDetectedAtMillis.toString(),
                newValue = plusStatusUpdate.plusUnsubscribeDetectedAtMillis.toString(),
            ).send()
        }

        if (plusStatusUpdate.plusPlanTypeChanged) {
            SettingsLog.update(
                propertyName = "plusPlanType",
                oldValue = currentSetting.plusPlanType.name,
                newValue = plusStatusUpdate.plusPlanType.name,
            ).send()
        }

        val unsubscribeDetectedAtMillis = plusStatusUpdate.plusUnsubscribeDetectedAtMillis

        settingPreference.edit {
            it[booleanPreferencesKey(Setting::isPlusMode.name)] = plusStatusUpdate.isPlusMode
            it[booleanPreferencesKey(Setting::isPlusTrial.name)] = plusStatusUpdate.isPlusTrial
            it[booleanPreferencesKey(Setting::isPlusSubscriptionSetToCancel.name)] = plusStatusUpdate.isPlusSubscriptionSetToCancel
            it[stringPreferencesKey(Setting::plusPlanType.name)] = plusStatusUpdate.plusPlanType.name

            if (unsubscribeDetectedAtMillis != null) {
                it[longPreferencesKey(Setting::plusUnsubscribeDetectedAtMillis.name)] = unsubscribeDetectedAtMillis
            } else {
                it.remove(longPreferencesKey(Setting::plusUnsubscribeDetectedAtMillis.name))
            }
        }
    }

    suspend fun recordBillingRetentionPromptShown(shownAtMillis: Long, unsubscribeDetectedAtMillis: Long?) = withContext(ioDispatcher) {
        settingPreference.edit {
            it[longPreferencesKey(Setting::plusRetentionPromptLastShownAtMillis.name)] = shownAtMillis

            if (unsubscribeDetectedAtMillis != null) {
                it[longPreferencesKey(Setting::plusRetentionPromptLastShownUnsubscribeDetectedAtMillis.name)] = unsubscribeDetectedAtMillis
            } else {
                it.remove(longPreferencesKey(Setting::plusRetentionPromptLastShownUnsubscribeDetectedAtMillis.name))
            }
        }
    }

    /**
     * 強制 PoP ログインの 1 回限りの目印が立っているかを返す。
     *
     * 画面の回転や途中離脱では消さず、ログインを完了したときに消去する。
     */
    suspend fun isForcePopLoginPending(): Boolean = withContext(ioDispatcher) {
        settingPreference.data.first()[booleanPreferencesKey(KEY_FORCE_POP_LOGIN_PENDING)] ?: false
    }

    /**
     * 強制 PoP ログインの 1 回限りの目印を保存または消去する。
     *
     * 画面の再生成で失われないよう、消去はログイン完了時のみ行う。
     */
    suspend fun setForcePopLoginPending(isPending: Boolean) = withContext(ioDispatcher) {
        settingPreference.edit { preferences ->
            val key = booleanPreferencesKey(KEY_FORCE_POP_LOGIN_PENDING)
            if (isPending) preferences[key] = true else preferences.remove(key)
        }
    }

    /** 端末で最後に PoP が成功した時刻（エポックミリ秒）を返す。未記録なら `null`。 */
    suspend fun lastPopSuccessEpochMillis(): Long? = withContext(ioDispatcher) {
        settingPreference.data.first()[longPreferencesKey(KEY_LAST_POP_SUCCESS_EPOCH_MILLIS)]
    }

    /** 端末で最後に PoP が成功した時刻（エポックミリ秒）を保存する。 */
    suspend fun setLastPopSuccessEpochMillis(epochMillis: Long) = withContext(ioDispatcher) {
        settingPreference.edit { preferences ->
            preferences[longPreferencesKey(KEY_LAST_POP_SUCCESS_EPOCH_MILLIS)] = epochMillis
        }
    }

    /** 端末で強制 PoP 再ログインを発動した通算回数を返す。 */
    suspend fun forcePopReloginCount(): Int = withContext(ioDispatcher) {
        settingPreference.data.first()[intPreferencesKey(KEY_FORCE_POP_RELOGIN_COUNT)] ?: 0
    }

    /** 強制 PoP 再ログインの通算回数を 1 増やし、更新後の回数を返す。 */
    suspend fun incrementForcePopReloginCount(): Int = withContext(ioDispatcher) {
        var nextCount = 0

        settingPreference.edit { preferences ->
            val key = intPreferencesKey(KEY_FORCE_POP_RELOGIN_COUNT)
            nextCount = (preferences[key] ?: 0) + 1
            preferences[key] = nextCount
        }

        nextCount
    }

    /** 現在のセッションで強制 PoP ログインが完了した時刻（エポックミリ秒）を返す。 */
    suspend fun forcePopLoginCompletedEpochMillis(): Long? = withContext(ioDispatcher) {
        settingPreference.data.first()[longPreferencesKey(KEY_FORCE_POP_LOGIN_COMPLETED_EPOCH_MILLIS)]
    }

    /** 強制 PoP ログインの完了時刻を保存する。通常ログインやセッション破棄では `null` で消去する。 */
    suspend fun setForcePopLoginCompletedEpochMillis(epochMillis: Long?) = withContext(ioDispatcher) {
        settingPreference.edit { preferences ->
            val key = longPreferencesKey(KEY_FORCE_POP_LOGIN_COMPLETED_EPOCH_MILLIS)
            if (epochMillis == null) preferences.remove(key) else preferences[key] = epochMillis
        }
    }

    /** ログイン完了後の最初の PoP 試行を識別する目印を設定する。 */
    suspend fun setPendingFirstPopAfterRelogin(isPending: Boolean) = withContext(ioDispatcher) {
        settingPreference.edit { preferences ->
            val key = booleanPreferencesKey(KEY_PENDING_FIRST_POP_AFTER_RELOGIN)
            if (isPending) preferences[key] = true else preferences.remove(key)
        }
    }

    /** ログイン完了後の最初の PoP 試行かを返しつつ、立っていた目印を消去する。 */
    suspend fun consumePendingFirstPopAfterRelogin(): Boolean = withContext(ioDispatcher) {
        var wasPending = false

        settingPreference.edit { preferences ->
            val key = booleanPreferencesKey(KEY_PENDING_FIRST_POP_AFTER_RELOGIN)
            wasPending = preferences[key] ?: false
            if (wasPending) preferences.remove(key)
        }

        wasPending
    }
}

private const val KEY_FORCE_POP_LOGIN_PENDING = "is_force_pop_login_pending"
private const val KEY_LAST_POP_SUCCESS_EPOCH_MILLIS = "last_pop_success_epoch_millis"
private const val KEY_FORCE_POP_RELOGIN_COUNT = "force_pop_relogin_count"
private const val KEY_FORCE_POP_LOGIN_COMPLETED_EPOCH_MILLIS = "force_pop_login_completed_epoch_millis"
private const val KEY_PENDING_FIRST_POP_AFTER_RELOGIN = "is_pending_first_pop_after_relogin"
