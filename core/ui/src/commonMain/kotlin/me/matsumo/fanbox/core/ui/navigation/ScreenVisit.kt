package me.matsumo.fanbox.core.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle.State
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigation3.runtime.NavEntryDecorator
import me.matsumo.fanbox.core.logs.category.BillingLog
import me.matsumo.fanbox.core.logs.category.ErrorsLog
import me.matsumo.fanbox.core.logs.category.PopLog
import me.matsumo.fanbox.core.logs.category.PostsLog
import me.matsumo.fanbox.core.logs.logger.isSelectedVisit
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.logs.logger.shouldReportPost
import me.matsumo.fanbox.core.logs.logger.visitScreen
import me.matsumo.fanbox.core.logs.logger.visits
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.LoginState
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body

val LocalUnlocked = compositionLocalOf { false }
val LocalSettledPage = compositionLocalOf { true }
private val LocalCurrentEntry = compositionLocalOf<DestinationKey?> { null }
private val LocalLastPost = compositionLocalOf<MutableState<String?>?> { null }
private val LocalActiveVisit = compositionLocalOf { false }

@Composable
internal fun rememberVisitDecorator(navigator: PixiViewNavigator): NavEntryDecorator<DestinationKey> = remember(navigator) {
    NavEntryDecorator { entry ->
        val key = navigator.backStack.lastOrNull { it.id == entry.contentKey }
        val top = key?.takeIf { it == navigator.backStack.lastOrNull() }

        EntryVisit(top) {
            val destination = key?.destination

            if (destination is Destination.BillingRetentionBottomSheet) {
                RetentionVisit(
                    destination = destination,
                    confirmed = LocalActiveVisit.current,
                )
            }

            entry.Content()
        }
    }
}

@Composable
private fun resumed(): Boolean {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()

    return LocalUnlocked.current && state == State.RESUMED
}

@Composable
private fun EntryVisit(key: DestinationKey?, content: @Composable () -> Unit) {
    val screen = key?.destination?.screenClass()
    val post = rememberSaveable { mutableStateOf<String?>(null) }
    val visible = resumed() && screen != null
    var confirmed by remember(key, visible) { mutableStateOf(false) }

    LaunchedEffect(key, visible) {
        if (!visible) return@LaunchedEffect
        if (key == null || screen == null) return@LaunchedEffect

        // シート置換中に一瞬露出する下の画面を除く。
        withFrameNanos { }
        if (screen != "Library") visitScreen(host = "entry", entry = key.id, screen = screen)
        confirmed = true
    }

    CompositionLocalProvider(
        LocalCurrentEntry provides key,
        LocalLastPost provides post,
        LocalActiveVisit provides confirmed,
        content = content,
    )
}

@Composable
fun LibraryVisit(tab: String, selected: String) {
    val key = LocalCurrentEntry.current
    val visible = LocalActiveVisit.current && resumed() && isSelectedVisit(tab, selected)

    LaunchedEffect(key, tab, visible) {
        if (visible && key != null) {
            visitScreen(
                host = "library",
                entry = key.id,
                screen = tab.replaceFirstChar { it.uppercase() },
            )
        }
    }
}

@Composable
fun TrackPost(post: PostDetail) {
    val key = LocalCurrentEntry.current ?: return
    val last = LocalLastPost.current ?: return
    val visible = LocalActiveVisit.current && LocalSettledPage.current

    LaunchedEffect(key, post.id, visible) {
        if (!shouldReportPost(visible, last.value, post.id.value)) return@LaunchedEffect

        val target = (key.destination as? Destination.PostDetail)?.postId
        val notified = key.fromNotification && last.value == null && target == post.id
        val origin = when {
            notified -> "notification"
            last.value != null -> "PostDetail"
            else -> visits.referrer
        }

        last.value = post.id.value
        PostsLog.viewed(
            postId = post.id.value,
            referrer = origin,
            type = post.body.label(),
            result = if (post.isRestricted) "restricted" else "viewable",
        ).send()
    }
}

@Composable
fun TrackError(error: ScreenState.Error, retry: Boolean) {
    val visible = LocalActiveVisit.current && LocalSettledPage.current && resumed()

    LaunchedEffect(error, visible) {
        if (!visible || !error.claim()) return@LaunchedEffect

        val required = error.popRequired

        if (required != null) {
            PopLog.requiredShown(endpoint = "post.info", required = required).send()
        } else {
            ErrorsLog.shown(screenRoute = visits.route, errorKind = error.kind, isRetry = retry).send()
        }
    }
}

@Composable
fun TrackStartupError(login: LoginState, retry: Boolean) {
    val visible = resumed()
    var shown by rememberSaveable(login) { mutableStateOf(false) }

    LaunchedEffect(login, visible) {
        if (!visible || shown) return@LaunchedEffect

        val reason = (login as? LoginState.Unverified)?.errorKind?.name ?: "session_unreadable"

        shown = true
        ErrorsLog.shown(screenRoute = "startup", errorKind = reason, isRetry = retry).send()
    }
}

private fun Body.label() = when (this) {
    is Body.Article -> "article"
    is Body.Image -> "image"
    is Body.File -> "file"
    is Body.Video -> "video"
    is Body.Text -> "text"
    is Body.Html -> "html"
    is Body.Unknown -> "unknown"
}

// 全 Destination と固定名の対応を網羅し、画面の追加時に対象の判断を必須にする。
@Suppress("CyclomaticComplexMethod")
private fun Destination.screenClass() = when (this) {
    is Destination.Library -> "Library"
    is Destination.PostDetail -> "PostDetail"
    is Destination.PostImage -> "PostImage"
    is Destination.PostSearch -> "PostSearch"
    is Destination.PostByCreatorSearch -> "PostByCreatorSearch"
    is Destination.BookmarkedPosts -> "BookmarkedPosts"
    is Destination.CreatorTop -> "CreatorTop"
    is Destination.CreatorPostsDownload -> "CreatorPostsDownload"
    is Destination.SupportingCreators -> "SupportingCreators"
    is Destination.FollowingCreators -> "FollowingCreators"
    is Destination.Payments -> "Payments"
    is Destination.FanCard -> "FanCard"
    is Destination.DownloadQueue -> "DownloadQueue"
    is Destination.About -> "About"
    is Destination.SettingTop -> "SettingTop"
    is Destination.SettingTheme -> "SettingTheme"
    is Destination.SettingLicense -> "SettingLicense"
    is Destination.SettingDirectory -> "SettingDirectory"
    is Destination.WelcomeTop -> "WelcomeTop"
    is Destination.WelcomeLogin -> "WelcomeLogin"
    is Destination.WelcomeWeb -> "WelcomeWeb"
    is Destination.SimpleAlertDialog -> null
    is Destination.SettingDeveloperDialog -> null
    is Destination.SettingTranslationDialog -> null
    is Destination.VersionHistoryBottomSheet -> null
    is Destination.BillingPlusBottomSheet -> "BillingPlusBottomSheet"
    is Destination.BillingRetentionBottomSheet -> "BillingRetentionBottomSheet"
    is Destination.Empty -> null
}

@Composable
private fun RetentionVisit(destination: Destination.BillingRetentionBottomSheet, confirmed: Boolean) {
    var reported by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(destination, confirmed) {
        if (!confirmed || reported) return@LaunchedEffect

        reported = true
        BillingLog.retentionPromptShown(
            planType = destination.planType,
            unsubscribeDetectedAtMillis = destination.detectedAt,
            isAnnualOfferShown = destination.isAnnualOfferShown,
        ).send()
    }
}
