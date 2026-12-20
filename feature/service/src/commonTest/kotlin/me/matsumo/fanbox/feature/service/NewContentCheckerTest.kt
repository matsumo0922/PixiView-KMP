package me.matsumo.fanbox.feature.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.NewPostNotificationContent
import me.matsumo.fanbox.feature.service.di.newContentCheckModule
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 通信開始の条件、通知と保存の順序、種別間の失敗の境界を検証する。 */
class NewContentCheckerTest {
    @Test
    fun resolvingCheckerDoesNotRequireRepositoryOrStorage() {
        val application = koinApplication { modules(newContentCheckModule) }

        try {
            application.koin.get<NewContentChecker>()
        } finally {
            application.close()
        }
    }

    @Test
    fun noPermissionClearsRecordsWithoutCreatingSource() = runTest {
        val fixture = checkWith { allowed = emptySet() }

        assertEquals(
            expected = listOf(
                "generation POST", "generation MESSAGE", "setting", "configure", "session",
                "can POST", "clear POST", "can MESSAGE", "clear MESSAGE",
            ),
            actual = fixture.events,
        )
    }

    @Test
    fun missingSessionSkipsWithoutClearing() = runTest {
        val fixture = checkWith { session = false }

        assertTrue(
            actual = fixture.events.none { it == "source" || it.startsWith("clear") },
        )
    }

    @Test
    fun onlyAllowedTypeRuns() = runTest {
        val fixture = checkWith { allowed = setOf(NewContentType.MESSAGE) }

        assertTrue("clear POST" in fixture.events)
        assertEquals(
            expected = setOf(NewContentType.MESSAGE),
            actual = fixture.saved.keys,
        )
    }

    @Test
    fun remoteDisablesBothChecks() = runTest {
        val fixture = checkWith {
            metadata = mapOf(
                "newPostCheck.enabled" to "false",
                "newMessageCheck.enabled" to "false",
            )
        }

        assertEquals(
            expected = "metadata",
            actual = fixture.events.last(),
        )
    }

    @Test
    fun intervalFailureStopsBothChecks() = runTest {
        val fixture = CheckFixture()

        fixture.failAt = "interval 3"
        verifyIntervalFailure(fixture)
    }

    private suspend fun verifyIntervalFailure(fixture: CheckFixture) {
        assertFailsWith<IllegalStateException> { fixture.run() }
        assertEquals(
            expected = "interval 3",
            actual = fixture.events.last(),
        )
    }

    @Test
    fun unauthorizedPostFetchStillChecksMessages() = runTest {
        val fixture = checkWith { unauthorized = true }

        assertTrue("failure HTTP 401" in fixture.events)
        assertTrue("log MESSAGE 2" in fixture.events)
    }

    @Test
    fun emptyFirstCheckUsesTimeBeforeMessageFetch() = runTest {
        val fixture = checkWith {
            record = null
            posts = emptyList()
            messages = emptyList()
        }

        assertEquals(
            expected = mapOf(NewContentType.MESSAGE to fixture.latest),
            actual = fixture.saved,
        )
        assertEquals(
            expected = listOf("now", "messages", "save MESSAGE 9"),
            actual = fixture.events.takeLast(3),
        )
    }

    @Test
    fun readMessagesAdvanceRecordWithoutSummary() = runTest {
        val fixture = checkWith { messages = messages.map { it.copy(isRead = true) } }

        assertEquals(fixture.latest, fixture.saved[NewContentType.MESSAGE])
        assertEquals(
            expected = "save MESSAGE 9",
            actual = fixture.events.last(),
        )
    }

    @Test
    fun adultTitleAndThumbnailAreHidden() = runTest {
        val fixture = checkWith { setting = setting.copy(isHideAdultContentsInNotification = true) }

        assertEquals(2, fixture.contents.size)
        assertTrue(
            actual = fixture.contents.all { it is NewPostNotificationContent.Hidden },
        )
    }

    @Test
    fun rejectedFirstItemDoesNotMoveSoundToNextItem() = runTest {
        val fixture = checkWith {
            rejected = setOf("2")
            metadata = mapOf("newContentCheck.intervalHours" to "6")
        }

        assertEquals(
            expected = listOf(
                "source", "metadata", "interval 6", "posts", "post 2 false", "post 1 true",
                "save POST 7", "summary posts [1]", "log POST 1",
                "now", "messages", "message 2 false", "message 1 true",
                "save MESSAGE 9", "summary messages [1]", "log MESSAGE 1",
            ),
            actual = fixture.events.dropWhile { it != "source" },
        )
    }

    @Test
    fun allRejectedStillSavesWithoutLogging() = runTest {
        val fixture = checkWith { rejected = setOf("1", "2") }

        assertEquals(2, fixture.saved.size)
        assertTrue(
            actual = fixture.events.none { it.startsWith("summary") || it.startsWith("log") },
        )
    }

    @Test
    fun exceptionDuringDeliveryDoesNotAdvanceRecord() = runTest {
        val fixture = checkWith { failAt = "post 1 true" }

        assertFalse("save POST 7" in fixture.events)
        assertTrue("log MESSAGE 2" in fixture.events)
    }

    @Test
    fun staleGenerationStillSummarizesShownNotifications() = runTest {
        val fixture = checkWith { isCleared = true }

        assertTrue(
            actual = fixture.saved.isEmpty(),
        )
        assertTrue("log POST 2" in fixture.events)
    }

    @Test
    fun summaryFailureKeepsRecordAndSkipsShownLog() = runTest {
        val fixture = checkWith { failAt = "summary posts [2, 1]" }

        assertEquals(fixture.latest, fixture.saved[NewContentType.POST])
        assertFalse("log POST 2" in fixture.events)
    }

    @Test
    fun cancellationEscapesWithoutCheckingMessages() = runTest {
        val fixture = CheckFixture()

        fixture.cancelAt = "post 1 true"
        verifyCancellation(fixture)
    }

    private suspend fun verifyCancellation(fixture: CheckFixture) {
        assertFailsWith<CancellationException> { fixture.run() }
        assertFalse("save POST 7" in fixture.events)
        assertFalse("messages" in fixture.events)
    }

    private suspend fun checkWith(configure: CheckFixture.() -> Unit): CheckFixture {
        val fixture = CheckFixture().apply(configure)

        fixture.run()

        return fixture
    }
}
