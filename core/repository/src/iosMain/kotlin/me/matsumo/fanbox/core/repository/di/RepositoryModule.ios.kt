package me.matsumo.fanbox.core.repository.di

import me.matsumo.fanbox.core.repository.DownloadPostsRepository
import me.matsumo.fanbox.core.repository.DownloadPostsRepositoryImpl
import me.matsumo.fanbox.core.repository.GuestCacheFactory
import me.matsumo.fanbox.core.repository.createGuestCache
import me.matsumo.fanbox.core.repository.pop.KeychainPopKeyStore
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyStore
import org.koin.core.module.Module
import org.koin.dsl.module

actual val repositorySubModule: Module = module {
    single<DownloadPostsRepository> {
        DownloadPostsRepositoryImpl(
            fanboxRepository = get(),
            userDataStore = get(),
            scope = get(),
        )
    }

    single<GuestCacheFactory> { GuestCacheFactory(::createGuestCache) }

    single<FanboxPopKeyStore> { KeychainPopKeyStore() }
}
