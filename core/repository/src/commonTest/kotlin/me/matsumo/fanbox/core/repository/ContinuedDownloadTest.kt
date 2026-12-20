package me.matsumo.fanbox.core.repository

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** OS 対応、要求の拒否と受信・保存の進捗を検証する。 */
class ContinuedDownloadTest {
    @Test
    fun unsupportedPlatformDoesNotSubmit() {
        val accepted = submitContinuation(false) { error("unsupported") }

        assertFalse(accepted)
    }

    @Test
    fun rejectionRetainsGracePeriod() {
        val rejected = submitContinuation(true) { false }
        val accepted = submitContinuation(true) { true }

        assertFalse(rejected)
        assertTrue(accepted)
    }

    @Test
    fun progressIncludesSavingEveryItem() {
        val progress = DownloadProgress()

        progress.receiving(0.5f)
        progress.receiving(0.2f)
        progress.receiving(Float.NaN)

        assertEquals(450, progress.units.value)

        progress.receiving(1.5f)

        assertEquals(900, progress.units.value)

        progress.saved(2)

        assertEquals(950, progress.units.value)
        assertFalse(progress.isSuccessful)

        progress.saved(2)

        assertEquals(1000, progress.units.value)
        assertTrue(progress.isSuccessful)
    }
}
