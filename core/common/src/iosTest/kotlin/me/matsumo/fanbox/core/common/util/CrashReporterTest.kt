package me.matsumo.fanbox.core.common.util

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.getStackTraceAddresses
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** iOS の実際の記録関数から登録先へ渡る値と、未登録時の挙動を検証する。 */
class CrashReporterTest {
    private val reporter = RecordingReporter()

    @AfterTest
    fun clearReporter() {
        registerCrashReporter(null)
    }

    @Test
    fun discardsCallsBeforeRegistrationAndAfterRemoval() {
        recordDiagnostics()
        registerCrashReporter(reporter)
        registerCrashReporter(null)
        recordDiagnostics()

        assertTrue(reporter.exceptions.isEmpty())
        assertTrue(reporter.keys.isEmpty())
    }

    @OptIn(ExperimentalNativeApi::class)
    @Test
    fun recordsOnlyTheOuterExceptionWithItsOwnAddresses() {
        val cause = IllegalArgumentException("Cookie: secret")
        val failure = IllegalStateException("Guest load failed (token=secret)", cause)

        registerCrashReporter(reporter)
        recordException(failure)

        val recorded = reporter.exceptions.single()

        assertEquals(
            expected = "IllegalStateException",
            actual = recorded.name,
        )
        assertEquals(
            expected = "",
            actual = recorded.message,
        )
        assertTrue(recorded.addresses.isNotEmpty())
        assertEquals(
            expected = failure.getStackTraceAddresses(),
            actual = recorded.addresses,
        )
    }

    @Test
    fun preservesTheFullDiagnostic() {
        val message = "Login check failed. kind=Forbidden, endpoint=post.info"
        val failure = IllegalStateException(message)

        registerCrashReporter(reporter)
        recordDiagnostic(failure)

        assertEquals(
            expected = message,
            actual = reporter.exceptions.single().message,
        )
    }

    @Test
    fun forwardsCustomKey() {
        registerCrashReporter(reporter)
        recordDiagnostics()

        assertEquals(
            expected = "guestBundleVersion" to "local",
            actual = reporter.keys.single(),
        )
    }

    private fun recordDiagnostics() {
        recordException(
            exception = IllegalStateException(),
        )
        setCrashReportKey(
            key = "guestBundleVersion",
            value = "local",
        )
    }

    /** 記録先が受け取った例外。 */
    private data class RecordedException(
        val name: String,
        val message: String,
        val addresses: List<Long>,
    )

    /** SDK を呼ばずに受信内容を保持する。 */
    private class RecordingReporter : CrashReporter {
        val exceptions = mutableListOf<RecordedException>()
        val keys = mutableListOf<Pair<String, String>>()

        override fun record(
            name: String,
            message: String,
            addresses: List<Long>,
        ) {
            exceptions += RecordedException(
                name = name,
                message = message,
                addresses = addresses,
            )
        }

        override fun setKey(key: String, value: String) {
            keys += key to value
        }
    }
}
