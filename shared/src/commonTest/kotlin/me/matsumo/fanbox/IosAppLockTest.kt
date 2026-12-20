package me.matsumo.fanbox

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** iOS の復帰と認証の前後関係を検証する。 */
class IosAppLockTest {
    @Test
    fun inactiveSuccessWaitsForResume() = runTest {
        val fixture = Fixture(this)

        fixture.begin()
        fixture.lock.pause()
        fixture.finish()

        assertFalse(fixture.allowed)

        fixture.lock.resume()

        assertTrue(fixture.allowed)
        assertEquals(1, fixture.prompts)
    }

    @Test
    fun resumeDuringPromptDoesNotDuplicate() = runTest {
        val fixture = Fixture(this)

        fixture.begin()
        fixture.lock.pause()
        fixture.lock.resume()
        fixture.finish()

        assertTrue(fixture.allowed)
        assertEquals(1, fixture.prompts)
    }

    @Test
    fun backgroundDiscardsAuthentication() = runTest {
        val fixture = Fixture(this)

        fixture.begin()
        fixture.lock.stop()
        fixture.finish()

        assertFalse(fixture.allowed)

        fixture.begin()

        assertEquals(2, fixture.prompts)
    }

    @Test
    fun unreadableSettingsRequireAuthentication() = runTest {
        val fixture = Fixture(this)

        fixture.unreadable = true
        fixture.lock.resume()
        fixture.answer.complete(false)
        testScheduler.advanceUntilIdle()

        assertEquals(2, fixture.reads)
        assertTrue(fixture.failed)
        assertFalse(fixture.allowed)
    }

    /** 認証が終わるタイミングを制御する。 */
    private class Fixture(scope: CoroutineScope) {
        val answer = CompletableDeferred<Boolean>()
        var allowed = false
        var failed = false
        var unreadable = false
        var prompts = 0
        var reads = 0
        val lock = IosAppLock(
            scope = scope,
            usesLock = {
                reads++
                check(!unreadable)
                true
            },
            updateLock = {},
            authenticate = {
                prompts++
                answer.await()
            },
            onFailure = { failed = true },
            onAccess = { allowed = it },
        )

        suspend fun begin() {
            lock.resume()
            yield()
        }

        suspend fun finish() {
            answer.complete(true)
            yield()
        }
    }
}
