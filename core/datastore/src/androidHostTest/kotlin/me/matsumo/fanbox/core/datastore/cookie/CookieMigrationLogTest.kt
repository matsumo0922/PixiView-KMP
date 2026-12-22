package me.matsumo.fanbox.core.datastore.cookie

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 移行結果として送信する段階を検証する。 */
class CookieMigrationLogTest {
    @Test
    fun onlyOutcomesAreReported() {
        assertFalse(CookieMigrationEvent.Started(1).isMigrationResult())
        assertFalse(CookieMigrationEvent.LogoutResumed.isMigrationResult())
        assertTrue(CookieMigrationEvent.Succeeded(1).isMigrationResult())
        assertTrue(CookieMigrationEvent.CleanupPending.isMigrationResult())

        for (stage in MigrationStage.entries) {
            assertTrue(CookieMigrationEvent.FallbackUsed(stage).isMigrationResult())
        }
    }
}
