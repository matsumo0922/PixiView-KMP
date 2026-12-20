package me.matsumo.fanbox.feature.library.notify

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import app.cash.paging.compose.LazyPagingItems
import app.cash.paging.compose.collectAsLazyPagingItems
import app.cash.paging.compose.itemContentType
import app.cash.paging.compose.itemKey
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.fanbox.Bell
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.error_no_data_notify
import me.matsumo.fanbox.core.resources.library_navigation_notify
import me.matsumo.fanbox.core.ui.AsyncLoadContents
import me.matsumo.fanbox.core.ui.LazyPagingItemsLoadContents
import me.matsumo.fanbox.core.ui.component.PixiViewTopBar
import me.matsumo.fanbox.core.ui.extensition.LocalNavigationType
import me.matsumo.fanbox.core.ui.extensition.PixiViewNavigationType
import me.matsumo.fanbox.core.ui.extensition.drawVerticalScrollbar
import me.matsumo.fanbox.core.ui.permission.rememberNotificationPermissionState
import me.matsumo.fanbox.core.ui.view.PagingErrorSection
import me.matsumo.fanbox.feature.library.notify.items.LibraryNotifyBellItem
import me.matsumo.fanbox.feature.library.notify.items.LibraryNotifyPermissionItem
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun LibraryNotifyRoute(
    openDrawer: () -> Unit,
    navigateTo: (Destination) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryNotifyViewModel = koinViewModel(),
) {
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()

    AsyncLoadContents(
        modifier = modifier,
        screenState = screenState,
    ) { uiState ->
        val paging = uiState.paging.collectAsLazyPagingItems()

        LibraryNotifyScreen(
            modifier = Modifier.fillMaxSize(),
            openDrawer = openDrawer,
            onClickBell = { navigateTo(Destination.PostDetail(it, Destination.PostDetail.PagingType.Unknown)) },
            pagingAdapter = paging,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryNotifyScreen(
    pagingAdapter: LazyPagingItems<Bell>,
    openDrawer: () -> Unit,
    onClickBell: (PostId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigationType = LocalNavigationType.current.type
    val state = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val notificationPermission = rememberNotificationPermissionState(referrer = "notify_tab")
    // 案内を一覧の外へスクロールして戻しても、通知タブを開いている間は 1 回だけ数える。
    // タブの状態はタブを切り替えても残るため、保存する状態には持たない。そのため、Activity が作り直されると数え直す。
    var isPermissionPromptReported by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            PixiViewTopBar(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.library_navigation_notify),
                navigationIcon = Icons.Default.Menu,
                onClickNavigation = if (navigationType != PixiViewNavigationType.PermanentNavigationDrawer) openDrawer else null,
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            HorizontalDivider()
        },
    ) { padding ->
        LazyPagingItemsLoadContents(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            lazyPagingItems = pagingAdapter,
            emptyMessageRes = Res.string.error_no_data_notify,
        ) {
            LazyColumn(
                modifier = Modifier.drawVerticalScrollbar(state),
                state = state,
            ) {
                // 新着投稿の通知の設定によらず、権限がない間は表示する。
                if (notificationPermission.isResolved && !notificationPermission.isGranted) {
                    item(key = "notification-permission") {
                        // 一覧を表示できず案内が出ないときは数えないよう、案内の項目が表示されたときに送る。
                        LaunchedEffect(Unit) {
                            if (isPermissionPromptReported) return@LaunchedEffect

                            isPermissionPromptReported = true
                            notificationPermission.reportPromptShown()
                        }

                        LibraryNotifyPermissionItem(
                            modifier = Modifier.fillMaxWidth(),
                            onClickRequest = notificationPermission::request,
                            opensSettings = notificationPermission.opensSettings,
                        )

                        HorizontalDivider()
                    }
                }

                items(
                    count = pagingAdapter.itemCount,
                    // fankt 0.1.0 で ID が value class になり、文字列補間が型名を含む形に変わった。
                    // 同じ通知が二度返っても Key was already used にならないよう index も併用する。
                    key = { index ->
                        pagingAdapter.itemKey {
                            when (it) {
                                is Bell.Comment -> "comment-${it.id.value}-$index"
                                is Bell.Like -> "like-${it.id}-$index"
                                is Bell.PostPublished -> "post-${it.id.value}-$index"
                            }
                        }(index)
                    },
                    contentType = pagingAdapter.itemContentType(),
                ) { index ->
                    pagingAdapter[index]?.let { bell ->
                        LibraryNotifyBellItem(
                            modifier = Modifier.fillMaxWidth(),
                            bell = bell,
                            onClickBell = onClickBell,
                        )

                        HorizontalDivider()
                    }
                }

                if (pagingAdapter.loadState.append is LoadState.Error) {
                    item {
                        PagingErrorSection(
                            modifier = Modifier.fillMaxWidth(),
                            onRetry = { pagingAdapter.retry() },
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }
}
