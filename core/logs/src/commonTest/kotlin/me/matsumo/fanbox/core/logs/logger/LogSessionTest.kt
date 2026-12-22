package me.matsumo.fanbox.core.logs.logger

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import me.matsumo.fanbox.core.logs.category.ApplicationLog
import me.matsumo.fanbox.core.model.Setting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** 初期化の前後と属性更新後で、各イベントが使用する設定を確認する。 */
class LogSessionTest {
    private val events = mutableListOf<Setting>()
    private val session = LogSession { sender }
    private val sender = object : LogSender {
        private lateinit var current: Setting

        override fun init(setting: Setting) {
            current = setting
        }

        override fun updateProperties(setting: Setting) = Unit

        override fun sendLog(log: JsonObject) {
            events.add(current)
        }
    }

    @Test
    fun sendsPendingEventOnceAfterInitializationAndUsesUpdatedSettings() = runTest {
        val initial = Setting.default().copy(pixiViewId = "test")
        val updated = initial.copy(isPlusMode = true)

        verifyDelivery(initial, updated)
    }

    private suspend fun verifyDelivery(initial: Setting, updated: Setting) {
        val log = ApplicationLog.open("normal").properties

        session.send(log)

        assertFalse(session.isConfigured.value)
        assertEquals(0, events.size)

        session.configure(initial)
        session.send(log)
        session.configure(updated)
        session.configureBackground(initial)
        session.send(log)

        assertEquals(
            expected = listOf(initial, initial, updated),
            actual = events,
        )
    }
}
