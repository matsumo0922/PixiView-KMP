package me.matsumo.fanbox.feature.service.di

import me.matsumo.fanbox.core.repository.DownloadService
import me.matsumo.fanbox.feature.service.DownloadServiceController
import me.matsumo.fanbox.feature.service.NewContentCheckScheduler
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val serviceModule = module {
    includes(newContentCheckModule)

    single {
        DownloadServiceController(
            context = androidContext(),
        )
    }
    single<DownloadService> { get<DownloadServiceController>() }

    single {
        NewContentCheckScheduler(
            context = androidContext(),
            newContentCheckDataStore = get(),
        )
    }
}
