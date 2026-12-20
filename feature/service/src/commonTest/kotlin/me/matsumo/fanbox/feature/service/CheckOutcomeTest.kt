package me.matsumo.fanbox.feature.service

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** 取得失敗・通知失敗を正常な見送りと区別する。 */
class CheckOutcomeTest {
    @Test
    fun missingCredentialsPreserveRecordsOnDeniedPermission() = runTest {
        val fixture = unavailableSession()

        verify(fixture, CheckOutcome.SKIPPED)

        assertFalse(
            actual = fixture.events.any { it.startsWith("clear") },
        )
        assertFalse("source" in fixture.events)
    }

    private fun unavailableSession() = CheckFixture().apply {
        session = false
        keepRecordsWithoutSession = true
        allowed = emptySet()
    }

    @Test
    fun noSession() = runTest {
        val fixture = CheckFixture()

        fixture.session = false

        verify(fixture, CheckOutcome.SKIPPED)
    }

    @Test
    fun failedSource() = runTest {
        val fixture = CheckFixture()

        fixture.unauthorized = true

        verify(fixture, CheckOutcome.FAILED)
    }

    @Test
    fun failedDelivery() = runTest {
        val fixture = CheckFixture()

        fixture.failAt = "post 1 true"

        verify(fixture, CheckOutcome.FAILED)
    }

    @Test
    fun completed() = runTest {
        val fixture = CheckFixture()

        verify(fixture, CheckOutcome.COMPLETED)
    }

    private suspend fun verify(fixture: CheckFixture, expected: CheckOutcome) {
        val outcome = fixture.run()

        assertEquals(expected, outcome)
    }
}
