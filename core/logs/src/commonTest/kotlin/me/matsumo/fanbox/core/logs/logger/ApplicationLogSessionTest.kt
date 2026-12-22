package me.matsumo.fanbox.core.logs.logger

import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import me.matsumo.fanbox.core.logs.category.ApplicationLog
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 設定待ちと表示期間ごとの起動・終了イベントを検証する。 */
class ApplicationLogSessionTest {
    private val scope = TestScope()
    private val configured = MutableStateFlow(false)
    private val clock = scope.testScheduler
    private val events = mutableListOf<ApplicationLog>()

    @AfterTest
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun opensOnceWhenAlreadyConfigured() {
        configured.value = true
        val stop = start()

        assertIs<ApplicationLog.Open>(events.single())
        stop()
    }

    @Test
    fun opensOnceWhenConfigurationCompletes() {
        val stop = start()

        assertTrue(events.isEmpty())
        configured.value = true
        clock.runCurrent()
        assertIs<ApplicationLog.Open>(events.single())

        stop()
    }

    @Test
    fun stoppingBeforeConfigurationCancelsThePendingOpen() {
        val stop = start()

        stop()
        configured.value = true
        clock.runCurrent()

        assertTrue(events.isEmpty())
    }

    @Test
    fun stoppingBeforeTheWaitingCoroutineResumesPreventsOpen() {
        val stop = start()

        configured.value = true
        stop()
        clock.runCurrent()

        assertTrue(events.isEmpty())
    }

    @Test
    fun measuresWholeSecondsFromOpenAndClosesOnlyOnce() {
        val stop = start()
        clock.advanceTimeBy(10.seconds)
        configured.value = true

        clock.advanceTimeBy(2750.milliseconds)
        stop()
        stop()

        assertEquals(2, events.size)
        assertIs<ApplicationLog.Open>(events.first())
        assertStayTime(
            event = events.last(),
            seconds = 2L,
        )
    }

    @Test
    fun restartingExcludesTimeInBackground() {
        configured.value = true
        val firstStop = start()
        clock.advanceTimeBy(1200.milliseconds)
        firstStop()

        clock.advanceTimeBy(20.seconds)
        val secondStop = start()
        clock.advanceTimeBy(3100.milliseconds)
        secondStop()

        assertEquals(4, events.size)
        assertIs<ApplicationLog.Open>(events[0])
        assertStayTime(events[1], 1L)
        assertIs<ApplicationLog.Open>(events[2])
        assertStayTime(events[3], 3L)
    }

    @Test
    fun rotationPreservesStayAndBackgroundEndsSession() {
        val session = ForegroundSession(::start)
        configured.value = true

        session.start()
        clock.advanceTimeBy(2.seconds)
        session.stop(true)
        session.start()
        assertEquals(1, events.size)

        clock.advanceTimeBy(3.seconds)
        session.stop(false)
        assertStayTime(events.last(), 5L)

        session.start()
        assertEquals(3, events.size)
        session.stop(false)
    }

    private fun start(): () -> Unit = scope.startApplicationLogging(
        isConfigured = configured,
        timeSource = clock.timeSource,
        sendLog = events::add,
    )

    private fun assertStayTime(event: ApplicationLog, seconds: Long) {
        assertIs<ApplicationLog.Close>(event)
        val stayTime = event.properties.getValue("stay_time").jsonPrimitive

        assertEquals(seconds, stayTime.long)
    }
}
