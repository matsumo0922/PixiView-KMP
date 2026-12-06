package me.matsumo.fanbox.core.datastore.di

import me.matsumo.fanbox.core.datastore.BlockDataStore
import me.matsumo.fanbox.core.datastore.BookmarkDataStore
import me.matsumo.fanbox.core.datastore.DiagnosticDataStore
import me.matsumo.fanbox.core.datastore.FlagDataStore
import me.matsumo.fanbox.core.datastore.LaunchLogDataStore
import me.matsumo.fanbox.core.datastore.NewContentCheckDataStore
import me.matsumo.fanbox.core.datastore.OfferBannerDataStore
import me.matsumo.fanbox.core.datastore.OldCookieDataStore
import me.matsumo.fanbox.core.datastore.RewardLogDataStore
import me.matsumo.fanbox.core.datastore.SettingDataStore
import org.koin.core.module.Module
import org.koin.dsl.module

expect val dataStoreHelperModule: Module

val dataStoreModule = module {

    single {
        DiagnosticDataStore(
            preferenceHelper = get(),
        )
    }

    single {
        SettingDataStore(
            preferenceHelper = get(),
            formatter = get(),
            ioDispatcher = get(),
        )
    }

    single {
        BookmarkDataStore(
            preferenceHelper = get(),
            ioDispatcher = get(),
        )
    }

    single {
        BlockDataStore(
            preferenceHelper = get(),
            ioDispatcher = get(),
        )
    }

    single {
        LaunchLogDataStore(
            preferenceHelper = get(),
            ioDispatcher = get(),
        )
    }

    single {
        RewardLogDataStore(
            preferenceHelper = get(),
        )
    }

    single {
        OldCookieDataStore(
            preferenceHelper = get(),
        )
    }

    single {
        FlagDataStore(
            preferenceHelper = get(),
        )
    }

    single {
        NewContentCheckDataStore(
            preferenceHelper = get(),
            ioDispatcher = get(),
        )
    }

    single {
        OfferBannerDataStore(
            preferenceHelper = get(),
            ioDispatcher = get(),
        )
    }
}
