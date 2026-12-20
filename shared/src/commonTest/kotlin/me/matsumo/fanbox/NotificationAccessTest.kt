package me.matsumo.fanbox

import me.matsumo.fanbox.feature.service.NotificationOpenRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 復帰時の再認証と通知の応答の順序を検証する。 */
class NotificationAccessTest {
    private val access = NotificationAccess()
    private val message = NotificationOpenRequest.LibraryMessage

    @Test
    fun waitsForNewUnlockAfterResume() {
        access.resume()
        access.unlock()
        access.pause()
        access.accept("first", message)
        access.resume()

        assertFalse(access.take(message))

        access.unlock()

        assertTrue(access.take(message))
        assertFalse(access.take(message))
    }

    @Test
    fun latestWinsWithoutReplayingDuplicate() {
        val post = NotificationOpenRequest.PostDetail("https://www.fanbox.cc/@abc/posts/42")

        assertEquals(
            expected = post,
            actual = notificationPostRequest(
                creatorId = "abc",
                postId = "42",
            ),
        )
        assertTrue(access.accept("first", message))
        assertTrue(access.accept("second", post))
        assertFalse(access.accept("first", message))

        access.unlock()
        assertFalse(access.take(post))

        access.resume()
        assertTrue(access.take(post))
    }

    @Test
    fun logoutDropsPending() {
        access.accept("first", message)
        access.clear()
        access.resume()
        access.unlock()

        assertFalse(access.take(message))
    }

    @Test
    fun rejectsInvalidPath() {
        val request = notificationPostRequest(
            creatorId = "abc/..",
            postId = "42",
        )

        assertNull(request)
    }
}
