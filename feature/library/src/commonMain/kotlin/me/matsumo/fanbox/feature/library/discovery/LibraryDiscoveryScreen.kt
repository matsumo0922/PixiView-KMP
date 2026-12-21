package me.matsumo.fanbox.feature.library.discovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.model.BillingReferrer
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.model.fanbox.CreatorId
import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.billing_plus_toast_require_plus
import me.matsumo.fanbox.core.resources.common_retry
import me.matsumo.fanbox.core.resources.creator_following_pixiv
import me.matsumo.fanbox.core.resources.creator_recommended
import me.matsumo.fanbox.core.resources.error_network
import me.matsumo.fanbox.core.resources.error_network_description
import me.matsumo.fanbox.core.resources.error_no_data
import me.matsumo.fanbox.core.resources.error_no_data_discovery
import me.matsumo.fanbox.core.resources.library_navigation_discovery
import me.matsumo.fanbox.core.resources.search_post_by_creator
import me.matsumo.fanbox.core.ui.AsyncLoadContents
import me.matsumo.fanbox.core.ui.appName
import me.matsumo.fanbox.core.ui.component.CreatorItem
import me.matsumo.fanbox.core.ui.component.PixiViewTopBar
import me.matsumo.fanbox.core.ui.extensition.LocalNavigationType
import me.matsumo.fanbox.core.ui.extensition.LocalSnackbarHostState
import me.matsumo.fanbox.core.ui.extensition.NavigatorExtension
import me.matsumo.fanbox.core.ui.extensition.PixiViewNavigationType
import me.matsumo.fanbox.core.ui.extensition.ToastExtension
import me.matsumo.fanbox.core.ui.extensition.drawVerticalScrollbar
import me.matsumo.fanbox.core.ui.theme.bold
import me.matsumo.fanbox.core.ui.view.ErrorView
import me.matsumo.fanbox.feature.library.component.LibraryDestination
import me.matsumo.fanbox.feature.library.discovery.components.LibraryDiscoverySearchPostCreatorItem
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun LibraryDiscoveryRoute(
    openDrawer: () -> Unit,
    navigateTo: (Destination) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryDiscoveryViewModel = koinViewModel(),
    navigatorExtension: NavigatorExtension = koinInject(),
    toastExtension: ToastExtension = koinInject(),
) {
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val followStates by viewModel.followStates.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val requirePlus = stringResource(Res.string.billing_plus_toast_require_plus, appName)

    SideEffect(true) {
        if (screenState !is ScreenState.Idle) {
            viewModel.fetch()
        }
    }

    AsyncLoadContents(
        modifier = modifier,
        screenState = screenState,
        retryAction = viewModel::fetch,
    ) { uiState ->
        LibraryDiscoveryScreen(
            modifier = Modifier.fillMaxSize(),
            setting = uiState.setting,
            failed = uiState.failed,
            followingCreators = uiState.followingCreators.toImmutableList(),
            recommendedCreators = uiState.recommendedCreators.toImmutableList(),
            followingPixivCreators = uiState.followingPixivCreators.toImmutableList(),
            followStates = followStates,
            openDrawer = openDrawer,
            fetch = viewModel::fetch,
            onClickSearch = { navigateTo(Destination.PostSearch(CreatorId(""), null, null)) },
            onClickPostByCreatorSearch = { navigateTo(Destination.PostByCreatorSearch(it)) },
            onClickCreator = { navigateTo(Destination.CreatorTop(it, true)) },
            onClickFollow = viewModel::follow,
            onClickUnfollow = viewModel::unfollow,
            onClickSupporting = { navigatorExtension.navigateToWebPage(it, LibraryDestination.Discovery.route) },
            onClickBillingPlus = {
                scope.launch { toastExtension.show(snackbarHostState, requirePlus) }
                navigateTo(Destination.BillingPlusBottomSheet(it))
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryDiscoveryScreen(
    setting: Setting,
    failed: Boolean,
    followingCreators: ImmutableList<CreatorDetail>,
    recommendedCreators: ImmutableList<CreatorDetail>,
    followingPixivCreators: ImmutableList<CreatorDetail>,
    followStates: ImmutableMap<UserId, Boolean>,
    openDrawer: () -> Unit,
    fetch: () -> Unit,
    onClickSearch: () -> Unit,
    onClickPostByCreatorSearch: (CreatorId) -> Unit,
    onClickCreator: (CreatorId) -> Unit,
    onClickFollow: (UserId) -> Unit,
    onClickUnfollow: (UserId) -> Unit,
    onClickSupporting: (String) -> Unit,
    onClickBillingPlus: (BillingReferrer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigationType = LocalNavigationType.current.type
    val state = rememberLazyGridState()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val columns = when (LocalNavigationType.current.type) {
        PixiViewNavigationType.BottomNavigation -> 1
        PixiViewNavigationType.NavigationRail -> 2
        PixiViewNavigationType.PermanentNavigationDrawer -> 2
        else -> 1
    }

    val empty = followingCreators.size + recommendedCreators.size + followingPixivCreators.size == 0

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            PixiViewTopBar(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.library_navigation_discovery),
                navigationIcon = Icons.Default.Menu,
                actionsIcon = Icons.Default.Search,
                onClickNavigation = if (navigationType != PixiViewNavigationType.PermanentNavigationDrawer) openDrawer else null,
                onClickActions = onClickSearch,
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            HorizontalDivider()
        },
    ) { padding ->
        PullToRefreshBox(
            modifier = Modifier.padding(padding),
            onRefresh = fetch,
            isRefreshing = false,
        ) {
            LazyVerticalGrid(
                modifier = Modifier.drawVerticalScrollbar(state, columns),
                state = state,
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                discoveryAction(
                    empty = empty,
                    failed = failed,
                    fetch = fetch,
                    onClickSearch = onClickSearch,
                )

                if (followingCreators.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TitleItem(
                            modifier = Modifier.fillMaxWidth(),
                            title = stringResource(Res.string.search_post_by_creator),
                        )
                    }

                    items(
                        items = followingCreators.take(5),
                        key = { item -> "search-${item.creatorId.value}" },
                        span = { GridItemSpan(maxLineSpan) },
                    ) { creatorDetail ->
                        LibraryDiscoverySearchPostCreatorItem(
                            modifier = Modifier.fillMaxWidth(),
                            creatorDetail = creatorDetail,
                            onSearchPostClick = {
                                if (setting.hasPrivilege) {
                                    onClickPostByCreatorSearch.invoke(it)
                                } else {
                                    onClickBillingPlus.invoke(BillingReferrer.DISCOVERY_CREATOR_SEARCH)
                                }
                            },
                        )
                    }
                }

                if (followingPixivCreators.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TitleItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (followingCreators.isNotEmpty()) 24.dp else 0.dp),
                            title = stringResource(Res.string.creator_following_pixiv),
                        )
                    }

                    items(
                        items = followingPixivCreators.take(6),
                        key = { item -> "pixiv-${item.creatorId.value}" },
                    ) { creatorDetail ->
                        CreatorItem(
                            modifier = Modifier.fillMaxWidth(),
                            creatorDetail = creatorDetail,
                            isFollowed = creatorDetail.isFollowedIn(followStates),
                            onClickCreator = onClickCreator,
                            onClickFollow = onClickFollow,
                            onClickUnfollow = onClickUnfollow,
                            onClickSupporting = onClickSupporting,
                        )
                    }
                }

                if (recommendedCreators.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TitleItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (followingCreators.isNotEmpty() || followingPixivCreators.isNotEmpty()) 24.dp else 0.dp),
                            title = stringResource(Res.string.creator_recommended),
                        )
                    }

                    items(
                        items = recommendedCreators,
                        key = { item -> "recommended-${item.creatorId.value}" },
                    ) { creatorDetail ->
                        CreatorItem(
                            modifier = Modifier.fillMaxWidth(),
                            creatorDetail = creatorDetail,
                            isFollowed = creatorDetail.isFollowedIn(followStates),
                            onClickCreator = onClickCreator,
                            onClickFollow = onClickFollow,
                            onClickUnfollow = onClickUnfollow,
                            onClickSupporting = onClickSupporting,
                        )
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
private fun TitleItem(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        modifier = modifier,
        text = title.uppercase(),
        style = MaterialTheme.typography.bodyMedium.bold(),
        color = MaterialTheme.colorScheme.primary,
    )
}

private fun LazyGridScope.discoveryAction(
    empty: Boolean,
    failed: Boolean,
    fetch: () -> Unit,
    onClickSearch: () -> Unit,
) {
    if (empty) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ErrorView(
                modifier = Modifier.fillMaxWidth(),
                title = if (failed) Res.string.error_network else Res.string.error_no_data,
                message = if (failed) Res.string.error_network_description else Res.string.error_no_data_discovery,
                serviceStatus = false,
                retryTitle = if (failed) Res.string.common_retry else Res.string.library_navigation_discovery,
                retryAction = if (failed) fetch else onClickSearch,
            )
        }
    } else if (failed) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            TextButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = fetch,
            ) {
                Text(
                    text = stringResource(Res.string.common_retry),
                )
            }
        }
    }
}
