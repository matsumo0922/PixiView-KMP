package me.matsumo.fanbox.feature.service.di

import kotlinx.coroutines.flow.first
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.datastore.NewContentCheckDataStore
import me.matsumo.fanbox.core.datastore.SettingDataStore
import me.matsumo.fanbox.core.datastore.cookie.MigratingFanboxCookieStorage
import me.matsumo.fanbox.core.logs.category.NotificationsLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.Platform
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.currentPlatform
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.hasStoredSession
import me.matsumo.fanbox.feature.service.NewContentCheckState
import me.matsumo.fanbox.feature.service.NewContentChecker
import me.matsumo.fanbox.feature.service.NewContentSource
import org.koin.core.scope.Scope
import org.koin.dsl.module
import kotlin.time.Instant

val newContentCheckModule = module {
    factory {
        NewContentChecker(
            state = StoredCheckState(this),
            sourceProvider = {
                RepositorySource(
                    repository = get(),
                )
            },
        )
    }
}

/** 各保存先を確認に必要になった時点で解決する。 */
private class StoredCheckState(scope: Scope) : NewContentCheckState {
    private val records by scope.inject<NewContentCheckDataStore>()
    private val settings by scope.inject<SettingDataStore>()
    private val cookies by scope.inject<MigratingFanboxCookieStorage>()
    private val config by scope.inject<PixiViewConfig>()

    override val keepRecordsWithoutSession = currentPlatform == Platform.IOS

    override suspend fun generation(type: NewContentType) = records.getRecordGeneration(type)
    override suspend fun loadSetting(): Setting = when (currentPlatform) {
        Platform.IOS -> settings.notificationSettings.first()
        Platform.Android -> settings.loadStoredSetting()
    }

    override fun configure(setting: Setting) = LogConfigurator.configure(config, setting)
    override suspend fun hasSession() = cookies.hasStoredSession()
    override suspend fun lastSeen(type: NewContentType) = records.getLastSeenCreatedAt(type)

    override suspend fun clear(type: NewContentType) {
        records.clearLastSeenCreatedAt(type)
    }

    override suspend fun save(
        type: NewContentType,
        timestamp: Instant,
        generation: Int,
    ) {
        records.setLastSeenCreatedAtIfGeneration(
            type = type,
            createdAt = timestamp,
            generation = generation,
        )
    }

    override fun logShown(type: NewContentType, count: Int) {
        val event = when (type) {
            NewContentType.POST -> NotificationsLog.newPostShown(count)
            NewContentType.MESSAGE -> NotificationsLog.newMessageShown(count)
        }

        event.send()
    }
}

/** 画面に認証切れを伝えず、ホームの先頭ページとメッセージを取得する。 */
private class RepositorySource(private val repository: FanboxRepository) : NewContentSource {
    override suspend fun metadata() = repository.getGuestMetadata()
    override suspend fun posts() = repository.getHomePostsInBackground(cursor = null).contents
    override suspend fun messages() = repository.getNewsLettersInBackground()
    override suspend fun blockedCreators() = repository.blockedCreators.first()
}
