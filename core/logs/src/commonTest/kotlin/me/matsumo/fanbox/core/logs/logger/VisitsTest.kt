package me.matsumo.fanbox.core.logs.logger

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 画面確定とページ確定の重複判定を検証する。 */
class VisitsTest {
    @Test
    fun onlyVisiblePromptOncePerVisit() {
        val history = Visits()

        history.enter("library", "1", "LibraryNotify")
        assertFalse(history.claimPrompt("SettingTop"))
        assertTrue(history.claimPrompt("LibraryNotify"))
        assertFalse(history.claimPrompt("LibraryNotify"))
        history.enter("library", "1", "LibraryHome")
        history.enter("library", "1", "LibraryNotify")
        assertTrue(history.claimPrompt("LibraryNotify"))
    }

    @Test
    fun entryIdentityAndReturnFromSheet() {
        val history = Visits()

        assertTrue(history.enter("main", "1", "PostDetail"))
        assertFalse(history.enter("main", "1", "PostDetail"))
        assertTrue(history.enter("main", "2", "PostDetail"))
        assertTrue(history.enter("main", "3", "BillingPlusBottomSheet"))
        assertTrue(history.enter("main", "2", "PostDetail"))
    }

    @Test
    fun onlySettledChangesCount() {
        assertFalse(shouldReportPost(false, null, "a"))
        assertTrue(shouldReportPost(true, null, "a"))
        assertFalse(shouldReportPost(true, "a", "a"))
        assertTrue(shouldReportPost(true, "a", "b"))
        assertTrue(shouldReportPost(true, "b", "a"))
    }

    @Test
    fun foregroundTapNeverLeaksToNextOpen() {
        ApplicationVisibility.end()
        ApplicationVisibility.incoming(true)
        assertEquals("notification", ApplicationVisibility.begin())
        ApplicationVisibility.incoming(false)
        ApplicationVisibility.end()
        assertEquals("normal", ApplicationVisibility.begin())
        ApplicationVisibility.end()
    }

    @Test
    fun previewOfStartTabDoesNotCount() {
        assertFalse(isSelectedVisit("Home", "Discovery"))
        assertTrue(isSelectedVisit("Home", "Home"))
    }
}
