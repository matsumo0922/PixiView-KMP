package me.matsumo.fanbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.logs.category.NotificationsLog
import me.matsumo.fanbox.core.logs.logger.ApplicationVisibility
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.ui.navigation.deepLinkDestinationOf
import me.matsumo.fanbox.feature.service.NotificationOpenRequest

private val reportingScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

fun openNotification(
    eventId: String,
    kind: String,
    creatorId: String?,
    postId: String,
) {
    if (kind == "post" && !postId.matches(Regex("[0-9]{1,32}"))) return

    val request = when (kind) {
        "post" -> notificationPostRequest(
            creatorId = creatorId,
            postId = postId,
        )

        "message" -> NotificationOpenRequest.LibraryMessage

        else -> return
    }

    if (!iosNotificationAccess.accept(eventId, request)) return

    ApplicationVisibility.incoming(true)

    val log = if (kind == "post") NotificationsLog.newPostTapped(1) else NotificationsLog.newMessageTapped(1)

    reportingScope.launch {
        LogConfigurator.isConfigured.first { it }
        log.send()
    }
}

internal actual fun onNotificationLogout() {
    iosNotificationAccess.clear()
    NotificationRuntime.logout()
}

@Composable
actual fun HandleDeepLink(
    onDeepLink: (Destination) -> Unit,
    onNotification: (Destination) -> Unit,
    onOpenLibraryMessage: () -> Unit,
) {
    ObserveIosAdConsent()
    RequestIosNotificationPermission()

    val navigate by rememberUpdatedState(onNotification)
    val openMessage by rememberUpdatedState(onOpenLibraryMessage)

    LaunchedEffect(Unit) {
        iosNotificationAccess.requests.filterNotNull().collect { request ->
            if (!iosNotificationAccess.take(request)) return@collect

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
