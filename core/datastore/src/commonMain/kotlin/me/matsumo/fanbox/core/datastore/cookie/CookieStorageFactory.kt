package me.matsumo.fanbox.core.datastore.cookie

import eu.anifantakis.lib.ksafe.KSafe
import io.github.aakira.napier.Napier
import me.matsumo.fanbox.core.datastore.OldCookieDataStore
import me.matsumo.fanbox.core.logs.category.SettingsLog
import me.matsumo.fanbox.core.logs.logger.send

/**
 * 移行を挟んだ Cookie 保存先を組み立てる。
 *
 * [kSafe] と、旧 Room を開く [legacyStorageFactory]、Room 導入より前の保存先である
 * [oldCookieDataStore] を受け取り、[MigratingFanboxCookieStorage] を返す。
 *
 * [kSafe] はアプリの生存期間中 1 つだけを使い、閉じないこと。`KSafe.close()` は同一プロセス内で
 * 作り直す場合のための操作であり、閉じた後はその実体への読み書きがすべて失敗する。
 * 同じファイルに対して複数の実体を作らないこと。
 */
internal fun createMigratingCookieStorage(
    kSafe: KSafe,
    legacyStorageFactory: () -> LegacyCookieStorage?,
    oldCookieDataStore: OldCookieDataStore,
): MigratingFanboxCookieStorage {
    val blobStore = KSafeCookieBlobStore(kSafe)

    return MigratingFanboxCookieStorage(
        secureStorage = SecureFanboxCookieStorage(blobStore),
        blobStore = blobStore,
        legacyStorageFactory = legacyStorageFactory,
        clearPreRoomSource = { oldCookieDataStore.save("") },
        onMigrationEvent = ::reportMigrationEvent,
    )
}

/**
 * 移行の経過を記録する。
 *
 * Cookie の値、payload、資格情報から導いた識別子は記録しない。件数と段階だけを残す。
 */
private fun reportMigrationEvent(event: CookieMigrationEvent) {
    val description = when (event) {
        is CookieMigrationEvent.Started -> "started (${event.recordCount} records)"
        is CookieMigrationEvent.Succeeded -> "succeeded (${event.recordCount} records)"
        is CookieMigrationEvent.FallbackUsed -> "fallback at ${event.stage.name}"
        CookieMigrationEvent.CleanupPending -> "cleanup pending"
        CookieMigrationEvent.LogoutResumed -> "logout resumed"
    }

    Napier.i { "Cookie migration: $description" }

    if (!event.isMigrationResult()) return

    SettingsLog.update(
        source = "migration",
        propertyName = "cookie_migration",
        oldValue = "",
        newValue = description,
    ).send()
}

/** 移行結果と旧データの削除失敗を記録し、開始やログアウトの再開は除外する。 */
internal fun CookieMigrationEvent.isMigrationResult(): Boolean = when (this) {
    is CookieMigrationEvent.Succeeded, is CookieMigrationEvent.FallbackUsed, CookieMigrationEvent.CleanupPending -> true
    is CookieMigrationEvent.Started, CookieMigrationEvent.LogoutResumed -> false
}
