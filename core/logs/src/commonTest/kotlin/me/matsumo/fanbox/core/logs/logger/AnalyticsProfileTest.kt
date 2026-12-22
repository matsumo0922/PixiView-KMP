package me.matsumo.fanbox.core.logs.logger

import me.matsumo.fanbox.core.logs.category.GuestLog
import me.matsumo.fanbox.core.model.FanboxErrorKind
import me.matsumo.fanbox.core.model.LoginState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 未確定の照会、同値とアカウントの切替を検証する。 */
class AnalyticsProfileTest {
    @Test
    fun transientLoginErrorDoesNotOverwriteState() {
        var calls = 0
        val profile = AnalyticsProfile { calls++ }

        profile.login(LoginState.LoggedOut)
        profile.login(LoginState.Unverified(FanboxErrorKind.Network))
        assertEquals("logged_out", profile.snapshot["login_state"])
        assertEquals(1, calls)
    }

    @Test
    fun permissionIsIndependentOfLibraryReset() {
        var calls = 0
        val profile = AnalyticsProfile { calls++ }

        profile.permission(true)
        profile.permission(true)
        profile.library(true)
        profile.library(null)

        assertEquals("enabled", profile.snapshot["notification_permission"])
        assertEquals("unknown", profile.snapshot["library_mode"])
        assertEquals(3, calls)
    }

    @Test
    fun unknownGuestTriggerIsAbsent() {
        val log = GuestLog.loaded("local", null)

        assertNull(log.properties.toAnalyticsEvent().parameters["trigger"])
    }
}
