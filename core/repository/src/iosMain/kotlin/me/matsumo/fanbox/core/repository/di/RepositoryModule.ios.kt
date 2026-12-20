package me.matsumo.fanbox.core.repository.di

import me.matsumo.fanbox.core.repository.DownloadDirectories
import me.matsumo.fanbox.core.repository.DownloadPostsRepository
import me.matsumo.fanbox.core.repository.DownloadTemporaryFiles
import me.matsumo.fanbox.core.repository.GuestCacheFactory
import me.matsumo.fanbox.core.repository.InterruptedDownloads
import me.matsumo.fanbox.core.repository.IosDownloadExecution
import me.matsumo.fanbox.core.repository.IosDownloadStorage
import me.matsumo.fanbox.core.repository.createDownloadRepository
import me.matsumo.fanbox.core.repository.createGuestCache
import me.matsumo.fanbox.core.repository.pop.KeychainPopKeyStore
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyStore
import org.koin.core.module.Module
import org.koin.dsl.module

actual val repositorySubModule: Module = module {
    single { DownloadDirectories() }
    single { InterruptedDownloads() }

    single<DownloadPostsRepository> {
        DownloadTemporaryFiles.prepare()

        createDownloadRepository(
            storage = IosDownloadStorage(
                selection = get(),
            ),
            userDataStore = get(),
            fanboxRepository = get(),
            scope = get(),
            parallelism = 2,
            execution = IosDownloadExecution(
                notices = get(),
            ),
        )
    }

    single<GuestCacheFactory> { GuestCacheFactory(::createGuestCache) }

    single<FanboxPopKeyStore> { KeychainPopKeyStore() }
}
