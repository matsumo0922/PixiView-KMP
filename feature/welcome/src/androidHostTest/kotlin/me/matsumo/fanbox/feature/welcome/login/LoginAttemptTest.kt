package me.matsumo.fanbox.feature.welcome.login

import me.matsumo.fanbox.core.logs.category.WelcomeLog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** 継続中の Web 照会と成功後の離脱が終端を増やさないことを確認する。 */
class LoginAttemptTest {
    @Test
    fun firstTerminalOnly() {
        val events = mutableListOf<WelcomeLog>()
        val attempt = LoginAttempt(
            method = "web",
            forced = true,
            emit = events::add,
        )

        assertIs<WelcomeLog.LoginStarted>(events.single())
        attempt.finish("success")
        attempt.finish("cancelled")
        assertEquals(2, events.size)
        assertEquals("\"success\"", events.last().properties["result"].toString())
    }
}
