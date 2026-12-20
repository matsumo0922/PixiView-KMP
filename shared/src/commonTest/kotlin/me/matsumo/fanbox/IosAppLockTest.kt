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

    @Test
    fun disabledDoesNotCoverOnSubsequentResumes() = runTest {
        val fixture = Fixture(this)

        fixture.enabled = false
        fixture.begin()

        assertTrue(fixture.covers.first())
        assertTrue(fixture.allowed)

        fixture.covers.clear()
        fixture.lock.pause()
        fixture.begin()
        fixture.lock.stop()
        fixture.begin()

        assertFalse(true in fixture.covers)
        assertEquals(0, fixture.prompts)
    }

    @Test
    fun enablingBeforeStopCoversBeforeReading() = runTest {
        val fixture = Fixture(this)

        fixture.enabled = false
        fixture.begin()
        fixture.enabled = true
        fixture.lock.stop()

        assertTrue(fixture.covers.last())

        fixture.begin()

        assertEquals(1, fixture.prompts)
        assertFalse(fixture.allowed)

        fixture.finish()
    }

    @Test
    fun readErrorAfterDisabledCoversWhileRetrying() = runTest {
        val fixture = Fixture(this)

        fixture.enabled = false
        fixture.begin()
        fixture.lock.pause()
        fixture.unreadable = true
        fixture.begin()

        assertTrue(fixture.covers.last())
        assertFalse(fixture.allowed)

        fixture.lock.stop()
    }

    /** 認証が終わるタイミングを制御する。 */
    private class Fixture(scope: CoroutineScope) {
        val answer = CompletableDeferred<Boolean>()
        val covers = mutableListOf<Boolean>()
        var enabled = true
        var allowed = false
        var failed = false
        var unreadable = false
        var prompts = 0
        var reads = 0
        val lock = IosAppLock(
            scope = scope,
            enabled = { enabled },
            usesLock = {
                reads++
                check(!unreadable)
                enabled
            },
            updateLock = { covers.add(it) },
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
