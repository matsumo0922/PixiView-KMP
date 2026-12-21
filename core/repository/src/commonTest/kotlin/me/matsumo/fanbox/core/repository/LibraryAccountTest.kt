package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.model.fanbox.UserId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/** 判定不能な一覧と、操作確定や利用者の変更に遅れて届く結果を検証する。 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryAccountTest {
    private val first = UserId(1)
    private val second = UserId(2)
    private val clock = TestTimeSource()
    private var saved: Pair<Long, Boolean>? = null
    private var calls = 0

    @Test
    fun followedCreatorsSkipPlanRequest() = runTest {
        val result = resolveLibraryMode(
            following = { Membership.Present },
            supporting = {
                calls++
                Membership.Empty
            },
        )

        assertFalse(requireNotNull(result))
        assertEquals(0, calls)
    }

    @Test
    fun supportingIsRequestedOnlyAfterFollowingCompletes() = runTest {
        val result = resolveLibraryMode(
            following = {
                delay(1.seconds)
                calls++
                Membership.Unknown
            },
            supporting = { if (calls == 1) Membership.Present else Membership.Unknown },
        )

        assertFalse(requireNotNull(result))
    }

    @Test
    fun normalModeDoesNotRefreshOnResume() = runTest {
        val account = start { false }
        clock += 16.seconds

        verifyNoRefresh(account)
    }

    private suspend fun TestScope.verifyNoRefresh(account: LibraryAccount) {
        account.resume()
        runCurrent()

        assertEquals(1, calls)
    }

    @Test
    fun emptyRequiresTwoCompleteLists() = runTest {
        checkPair(true, Membership.Empty)
        checkPair(null, membership(0, true))
        checkPair(false, membership(1, true))
    }

    private suspend fun checkPair(expected: Boolean?, value: Membership) {
        val empty = membership(0, false)
        val result = resolveLibraryMode(
            following = { empty },
            supporting = { value },
        )

        assertEquals(expected, result)
    }

    @Test
    fun failureAndTimeoutAreUnknownUnlessOtherListHasItems() = runTest {
        verifyFailure(Membership.Empty, null)
        verifyFailure(Membership.Present, false)
        verifyTimeout()
    }

    private suspend fun verifyFailure(other: Membership, expected: Boolean?) {
        val result = resolveLibraryMode(
            following = { error("offline") },
            supporting = { other },
        )

        assertEquals(expected, result)
    }

    private suspend fun verifyTimeout() {
        val result = resolveLibraryMode(
            following = { Membership.Empty },
            supporting = {
                delay(6.seconds)
                Membership.Empty
            },
        )

        assertNull(result)
    }

    @Test
    fun failedOptimisticFollowDoesNotLeaveDiscovery() = runTest {
        saved = first.value to true
        val account = start { null }
        rejectFollow(account)
    }

    private suspend fun rejectFollow(account: LibraryAccount) {
        val failed = runCatching {
            account.changeFollow(true) {
                assertTrue(requireNotNull(account.mode.value).simplified)
                error("offline")
            }
        }

        assertEquals("offline", failed.exceptionOrNull()?.message)
        assertTrue(requireNotNull(account.mode.value).simplified)
        assertEquals(first.value to true, saved)
    }

    @Test
    fun confirmedFollowSupersedesOldEmptyResponse() = runTest {
        saved = first.value to true
        val account = race { it.changeFollow(true) {} }

        verifyNormal(account)
    }

    private fun verifyNormal(account: LibraryAccount) {
        val mode = requireNotNull(account.mode.value)

        assertFalse(mode.simplified)
        assertTrue(mode.discoveryRoot)
        assertEquals(first.value to false, saved)
    }

    @Test
    fun logoutDiscardsLateResponse() = runTest {
        val account = race { it.bind(null) }

        assertNull(account.mode.value)
        assertNull(saved)
    }

    @Test
    fun switchingAccountsDiscardsLateResponse() = runTest {
        val account = race { it.bind(second) }

        assertEquals(second, account.mode.value?.userId)
        assertEquals(second.value to false, saved)
    }

    private suspend fun TestScope.race(action: suspend (LibraryAccount) -> Unit): LibraryAccount {
        val gate = CompletableDeferred<Boolean>()
        val account = start {
            if (calls == 1) withContext(NonCancellable) { gate.await() } else false
        }

        action(account)
        gate.complete(true)
        runCurrent()

        return account
    }

    @Test
    fun cachedDiscoveryIsUsableWhileOfflineCheckIsPending() = runTest {
        saved = first.value to true
        val account = start { CompletableDeferred<Boolean>().await() }

        assertTrue(requireNotNull(account.mode.value).simplified)
    }

    @Test
    fun noSessionClearsTheCacheAndSkipsResumeChecks() = runTest {
        val account = start { true }
        account.bind(null)

        verifyLoggedOut(account)
    }

    private suspend fun TestScope.verifyLoggedOut(account: LibraryAccount) {
        clock += 20.seconds
        account.resume()
        runCurrent()

        assertNull(account.mode.value)
        assertNull(saved)
        assertEquals(1, calls)
    }

    @Test
    fun unknownKeepsSavedMode() = runTest {
        saved = first.value to true
        val account = start { null }

        assertTrue(requireNotNull(account.mode.value).simplified)
    }

    @Test
    fun oldFollowCannotRestoreNormalAfterRelogin() = runTest {
        val account = start { true }

        account.changeFollow(true) { relogin(account) }
        assertTrue(requireNotNull(account.mode.value).simplified)
    }

    private suspend fun TestScope.relogin(account: LibraryAccount) {
        account.bind(null)
        account.bind(first)
        runCurrent()
    }

    @Test
    fun lastUnfollowTriggersFreshCheck() = runTest {
        val account = start { calls > 1 }
        account.changeFollow(false) {}
        verifyEmpty(account)
    }

    private fun TestScope.verifyEmpty(account: LibraryAccount) {
        runCurrent()

        assertEquals(2, calls)
        assertTrue(requireNotNull(account.mode.value).simplified)
        assertEquals(first.value to true, saved)
    }

    @Test
    fun ignoresOtherUsersSavedValueAndDoesNotStoreUnknown() = runTest {
        saved = second.value to true
        val account = start { null }
        verifyFallback(account)
    }

    private fun verifyFallback(account: LibraryAccount) {
        assertFalse(requireNotNull(account.mode.value).simplified)
        assertNull(saved)
    }

    @Test
    fun resumeIsThrottledAndDetectsExternalSupport() = runTest {
        val account = start { calls == 1 }
        resumeTwice(account)
        verifyNormal(account)
    }

    private suspend fun TestScope.resumeTwice(account: LibraryAccount) {
        account.resume()
        runCurrent()
        assertEquals(1, calls)

        clock += 16.seconds
        account.resume()
        runCurrent()
        assertEquals(2, calls)
    }

    private suspend fun TestScope.start(resolve: suspend () -> Boolean?): LibraryAccount {
        val account = LibraryAccount(
            scope = backgroundScope,
            read = { saved },
            save = { owner, mode -> saved = if (owner != null && mode != null) owner to mode else null },
            resolve = {
                calls++
                resolve()
            },
            clock = clock,
        )

        account.bind(first)
        runCurrent()

        return account
    }
}
