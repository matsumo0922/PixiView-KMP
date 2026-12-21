package me.matsumo.fanbox.feature.library.component

import kotlin.test.Test
import kotlin.test.assertEquals

/** 発見を戻り先に維持した状態での表示切替を検証する。 */
class LibraryDestinationTest {
    @Test
    fun onlyHomeIsRedirectedWhileSimplified() {
        assertEquals(
            expected = LibraryDestination.Discovery,
            actual = LibraryDestination.Home.visibleIn(true),
        )
        assertEquals(
            expected = LibraryDestination.Message,
            actual = LibraryDestination.Message.visibleIn(true),
        )
        assertEquals(
            expected = LibraryDestination.Notify,
            actual = LibraryDestination.Notify.visibleIn(true),
        )
    }

    @Test
    fun homeIsSelectableAfterFollowing() {
        assertEquals(
            expected = LibraryDestination.Home,
            actual = LibraryDestination.Home.visibleIn(false),
        )
    }
}
