package me.matsumo.fanbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/** iOS は今回の復帰の解除結果を通知の遷移にも使う。Android の認証は FragmentManager の接続後に行う。 */
@Composable
internal fun ObserveIosAppLock(
    enabled: Boolean,
    usesLock: suspend () -> Boolean,
    updateLock: (Boolean) -> Unit,
    authenticate: suspend () -> Boolean,
    onFailure: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val check by rememberUpdatedState(authenticate)
    val enabledNow by rememberUpdatedState(enabled)
    val read by rememberUpdatedState(usesLock)
    val update by rememberUpdatedState(updateLock)
    val fail by rememberUpdatedState(onFailure)

    DisposableEffect(lifecycle) {
        val lock = IosAppLock(
            scope = scope,
            enabled = { enabledNow },
            usesLock = { read() },
            updateLock = { update(it) },
            authenticate = { check() },
            onFailure = { fail() },
            onAccess = ::setNotificationAccess,
        )
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) = lock.resume()
            override fun onPause(owner: LifecycleOwner) = lock.pause()
            override fun onStop(owner: LifecycleOwner) = lock.stop()
        }

        lifecycle.addObserver(observer)

        onDispose {
            lifecycle.removeObserver(observer)
            lock.stop()
        }
    }
}

internal val iosAppUnlocked = MutableStateFlow(false)

private fun setNotificationAccess(allowed: Boolean) {
    iosAppUnlocked.value = allowed

    if (allowed) {
        iosNotificationAccess.resume()
        iosNotificationAccess.unlock()
    } else {
        iosNotificationAccess.pause()
    }
}

/** 生体認証による一時停止では認証結果を保持し、背景移行では判定を破棄する。 */
internal class IosAppLock(
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    private val usesLock: suspend () -> Boolean,
    private val updateLock: (Boolean) -> Unit,
    private val authenticate: suspend () -> Boolean,
    private val onFailure: () -> Unit,
    private val onAccess: (Boolean) -> Unit,
) {
    private var check: Job? = null
    private var active = false
    private var prompting = false
    private var verified = false
    private var needsCover = true

    fun resume() {
        if (active) return

        active = true

        if (verified) {
            unlock()
        } else if (!prompting) {
            coverIfNeeded()
            check = scope.launch { verify() }
        }
    }

    fun pause() {
        active = false
        verified = false

        if (!prompting) check?.cancel()

        onAccess(false)
    }

    fun stop() {
        prompting = false
        pause()
        coverIfNeeded()
    }

    private fun coverIfNeeded() {
        // 未判定、前回 ON、または画面で新たに ON にしたときは読込完了前から覆う。
        if (needsCover || enabled()) updateLock(true)
    }

    private suspend fun verify() {
        val locked = readSetting()

        currentCoroutineContext().ensureActive()

        needsCover = locked

        if (locked) {
            updateLock(true)
            prompting = true
            val success = authenticate()

            currentCoroutineContext().ensureActive()
            prompting = false

            if (!success) {
                onFailure()
                return
            }
        }

        verified = true

        if (active) unlock()
    }

    private fun unlock() {
        updateLock(false)
        onAccess(true)
    }

    private suspend fun readSetting(): Boolean {
        // 一時障害は再試行し、なお読めなければ認証を必須にする。
        val value = load()

        if (value != null) return value

        needsCover = true
        updateLock(true)
        delay(1.seconds)

        return load() ?: true
    }

    private suspend fun load(): Boolean? = try {
        usesLock()
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        Napier.w(failure) { "Cannot read app lock settings" }
        null
    }
}
