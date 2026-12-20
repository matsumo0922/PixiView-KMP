package me.matsumo.fanbox.feature.service.di

import me.matsumo.fanbox.feature.service.NewContentCheckScheduler
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val serviceModule = module {
    includes(newContentCheckModule)

    single {
        NewContentCheckScheduler(
            context = androidContext(),
            newContentCheckDataStore = get(),
        )
    }
}
