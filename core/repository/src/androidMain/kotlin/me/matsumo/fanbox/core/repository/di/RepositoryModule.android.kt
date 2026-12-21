package me.matsumo.fanbox.core.repository.di

import android.content.Context
import me.matsumo.fanbox.core.repository.AndroidDownloadExecution
import me.matsumo.fanbox.core.repository.AndroidDownloadStorage
import me.matsumo.fanbox.core.repository.DownloadPostsRepository
import me.matsumo.fanbox.core.repository.GuestCacheFactory
import me.matsumo.fanbox.core.repository.createDownloadRepository
import me.matsumo.fanbox.core.repository.pop.AndroidKeystorePopKeyStore
import me.matsumo.fankt.fanbox.FanboxGuestCache
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyStore
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

actual val repositorySubModule: Module = module {
    single<DownloadPostsRepository> {
        createDownloadRepository(
            storage = AndroidDownloadStorage(
                context = get(),
                userDataStore = get(),
            ),
            userDataStore = get(),
            fanboxRepository = get(),
            scope = get(),
            parallelism = null,
            execution = AndroidDownloadExecution(
                service = get(),
            ),
        )
    }

    single<FanboxPopKeyStore> { AndroidKeystorePopKeyStore() }

    // guest bundle は配信先から取得し直せるため、OS が消せる cacheDir に置く。
    single<GuestCacheFactory> {
        val context = get<Context>()

        GuestCacheFactory { directoryName ->
            FanboxGuestCache(context, File(context.cacheDir, "fanbox-guest/$directoryName"))
        }
    }
}
