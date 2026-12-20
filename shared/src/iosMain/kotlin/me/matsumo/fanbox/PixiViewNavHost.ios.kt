package me.matsumo.fanbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.category.NotificationsLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.ui.navigation.deepLinkDestinationOf
import me.matsumo.fanbox.feature.service.NotificationOpenRequest

private val access = NotificationAccess()
private val reportingScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

fun openNotification(
    eventId: String,
    kind: String,
    creatorId: String?,
    postId: String,
) {
    val request = when (kind) {
        "post" -> notificationPostRequest(
            creatorId = creatorId,
            postId = postId,
        )

        "message" -> NotificationOpenRequest.LibraryMessage

        else -> return
    }

    if (!access.accept(eventId, request)) return

    val log = if (kind == "post") NotificationsLog.newPostTapped(1) else NotificationsLog.newMessageTapped(1)

    reportingScope.launch {
        LogConfigurator.isConfigured.first { it }
        log.send()
    }
}

internal actual fun onNotificationLogout() = access.clear()

@Composable
actual fun HandleDeepLink(
    onDeepLink: (Destination) -> Unit,
    onOpenLibraryMessage: () -> Unit,
) {
    val navigate by rememberUpdatedState(onDeepLink)
    val openMessage by rememberUpdatedState(onOpenLibraryMessage)

    LaunchedEffect(Unit) {
        access.requests.filterNotNull().collect { request ->
            if (!access.take(request)) return@collect

            dispatchNotification(
                request = request,
                navigate = navigate,
                openMessage = openMessage,
            )
        }
    }
}

private fun dispatchNotification(
    request: NotificationOpenRequest,
    navigate: (Destination) -> Unit,
    openMessage: () -> Unit,
) {
    when (request) {
        is NotificationOpenRequest.PostDetail -> deepLinkDestinationOf(request.url)?.let(navigate)
        NotificationOpenRequest.LibraryMessage -> openMessage()
    }
}

@Composable
internal actual fun ObserveNotificationAccess(
    usesLock: suspend () -> Boolean,
    updateLock: (Boolean) -> Unit,
    authenticate: suspend () -> Boolean,
    onFailure: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val check by rememberUpdatedState(authenticate)

    val read by rememberUpdatedState(usesLock)
    val update by rememberUpdatedState(updateLock)
    val fail by rememberUpdatedState(onFailure)

    DisposableEffect(lifecycle) {
        val observer = NotificationLockObserver(
            scope = scope,
            usesLock = { read() },
            updateLock = { update(it) },
            authenticate = { check() },
            onFailure = { fail() },
        )

        lifecycle.addObserver(observer)

        onDispose {
            lifecycle.removeObserver(observer)
            observer.stop()
        }
    }
}

/** 生体認証中の一時停止では同じ認証を待ち、背景移行時には進行中の判定を破棄する。 */
private class NotificationLockObserver(
    private val scope: CoroutineScope,
    private val usesLock: suspend () -> Boolean,
    private val updateLock: (Boolean) -> Unit,
    private val authenticate: suspend () -> Boolean,
    private val onFailure: () -> Unit,
) : DefaultLifecycleObserver {
    private var check: Job? = null
    private var prompting = false
    private var active = false
    private var authenticatedWhileInactive = false

    override fun onResume(owner: LifecycleOwner) {
        active = true
        access.resume()

        if (authenticatedWhileInactive) {
            authenticatedWhileInactive = false
            return
        }

        if (check?.isActive == true) return

        check = scope.launch { verify() }
    }

    override fun onPause(owner: LifecycleOwner) {
        active = false

        if (!prompting) check?.cancel()

        access.pause()
    }

    override fun onStop(owner: LifecycleOwner) = stop()

    fun stop() {
        check?.cancel()
        check = null
        active = false
        prompting = false
        authenticatedWhileInactive = false
        access.pause()
    }

    private suspend fun verify() {
        val locked = suspendRunCatching { usesLock() }.getOrElse {
            Napier.w { "Cannot read app lock settings" }
            return
        }

        currentCoroutineContext().ensureActive()
        updateLock(locked)

        if (!locked) {
            access.unlock()
            return
        }

        prompting = true
        val verified = authenticate()

        currentCoroutineContext().ensureActive()
        prompting = false

        if (!verified) {
            onFailure()
            return
        }

        authenticatedWhileInactive = !active
        updateLock(false)
        access.unlock()
    }
}
