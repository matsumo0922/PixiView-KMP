package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.logger.analyticsProfile
import me.matsumo.fanbox.core.model.fanbox.UserId
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 本人確認済みのアカウントで使用するナビゲーション。通常に復帰しても起動中の戻り先を維持する。 */
data class LibraryMode(
    val userId: UserId,
    val simplified: Boolean,
    val discoveryRoot: Boolean,
)

/** 一覧から確定できる登録状況。全件がデコードで除外された場合は不明とする。 */
internal enum class Membership {
    Present,
    Empty,
    Unknown,
}

internal fun membership(size: Int, incomplete: Boolean): Membership = when {
    size > 0 -> Membership.Present
    incomplete -> Membership.Unknown
    else -> Membership.Empty
}

/** フォローだけで通常表示を確定できない場合に限り、支援も確認する。 */
internal suspend fun resolveLibraryMode(
    following: suspend () -> Membership,
    supporting: suspend () -> Membership,
): Boolean? {
    val creators = checkMembership(following)

    if (creators == Membership.Present) return false

    val plans = checkMembership(supporting)

    return when {
        plans == Membership.Present -> false
        creators == Membership.Empty && plans == Membership.Empty -> true
        else -> null
    }
}

private suspend fun checkMembership(fetch: suspend () -> Membership): Membership {
    val result = withTimeoutOrNull(5.seconds) {
        suspendRunCatching(
            reportFailure = { Napier.w { "Library membership unavailable" } },
            block = fetch,
        ).getOrDefault(Membership.Unknown)
    }

    return result ?: Membership.Unknown
}

/** アカウントごとの表示判定。通信はロックの外で実行し、照会の世代が一致するときだけ保存する。 */
class LibraryAccount internal constructor(
    private val scope: CoroutineScope,
    private val read: suspend () -> Pair<Long, Boolean>?,
    private val save: suspend (Long?, Boolean?) -> Unit,
    private val resolve: suspend () -> Boolean?,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private val mutex = Mutex()
    private val current = MutableStateFlow<LibraryMode?>(null)
    val mode = current.asStateFlow()

    private var owner: UserId? = null
    private var session = 0L
    private var generation = 0L
    private var pending: Job? = null
    private var lastCheck: TimeMark? = null

    /** ログインが確定したときに呼ぶ。ログアウトとテスト用ログインでは null を渡す。 */
    suspend fun bind(userId: UserId?) = mutex.withLock {
        if (userId != null && userId == owner) return@withLock

        switchAccount(userId)
    }

    private suspend fun switchAccount(userId: UserId?) {
        session++
        invalidate()
        analyticsProfile.library(null)
        current.value = null
        owner = userId

        if (userId == null) {
            persist(null, null)
            return
        }

        val saved = withTimeoutOrNull(1.seconds) {
            suspendRunCatching { read() }.getOrNull()
        }

        when {
            saved == null -> Unit
            saved.first == userId.value -> publish(userId, saved.second)
            else -> persist(null, null)
        }

        refresh(userId)
    }

    /** 簡易表示中の復帰時に外部での支援を確認する。通常表示では起動時とフォロー解除成功時に再判定する。 */
    suspend fun resume() = mutex.withLock {
        val mode = current.value ?: return@withLock

        if (!mode.simplified) return@withLock

        val recent = lastCheck?.elapsedNow()?.let { it < 15.seconds } == true

        if (!recent && pending?.isActive != true) refresh(mode.userId)
    }

    private fun invalidate() {
        generation++
        pending?.cancel()
        pending = null
    }

    private fun refresh(userId: UserId) {
        invalidate()
        lastCheck = clock.markNow()
        val expected = generation

        pending = scope.launch {
            val result = resolve()

            mutex.withLock {
                if (expected == generation) applyResult(userId, result)
            }
        }
    }

    private suspend fun applyResult(userId: UserId, result: Boolean?) {
        if (result == null && current.value != null) return

        publish(userId, result == true)

        if (result != null) persist(userId, result)
    }

    private fun publish(userId: UserId, simplified: Boolean) {
        // 発見から通常表示に戻っても、その起動中の戻る操作は発見へ戻す。
        analyticsProfile.library(simplified)
        current.value = LibraryMode(
            userId = userId,
            simplified = simplified,
            discoveryRoot = simplified || current.value?.discoveryRoot == true,
        )
    }

    private suspend fun persist(userId: UserId?, simplified: Boolean?) {
        withTimeoutOrNull(1.seconds) {
            suspendRunCatching { save(userId?.value, simplified) }
        } ?: Napier.w { "Library preference write timed out" }
    }

    /** 楽観更新の成否は扱わず、通信が成功したセッションだけに結果を反映する。 */
    internal suspend fun changeFollow(isFollowed: Boolean, request: suspend () -> Unit) {
        val expected = mutex.withLock { session }

        request()

        mutex.withLock {
            val userId = owner ?: return@withLock

            if (expected == session) confirmed(userId, isFollowed)
        }
    }

    private suspend fun confirmed(userId: UserId, isFollowed: Boolean) {
        if (!isFollowed) {
            refresh(userId)
            return
        }

        invalidate()
        applyResult(userId, false)
    }
}
