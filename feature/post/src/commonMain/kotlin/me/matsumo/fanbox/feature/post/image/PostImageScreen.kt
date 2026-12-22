package me.matsumo.fanbox.feature.post.image

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.queue_added
import me.matsumo.fanbox.core.resources.queue_added_action
import me.matsumo.fanbox.core.ui.AsyncLoadContents
import me.matsumo.fanbox.core.ui.animation.Zoomable
import me.matsumo.fanbox.core.ui.animation.rememberZoomableState
import me.matsumo.fanbox.core.ui.component.PixiViewTopBar
import me.matsumo.fanbox.core.ui.extensition.IndicatorPlaceHolder
import me.matsumo.fanbox.core.ui.extensition.LocalSnackbarHostState
import me.matsumo.fanbox.core.ui.extensition.ToastExtension
import me.matsumo.fanbox.feature.post.gif.GifPage
import me.matsumo.fanbox.feature.post.gif.PostImagePreview
import me.matsumo.fanbox.feature.post.image.items.PostImageMenuDialog
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Duration.Companion.seconds

@Composable
internal fun PostImageRoute(
    destination: Destination.PostImage,
    navigateTo: (Destination) -> Unit,
    terminate: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PostImageViewModel = koinViewModel(),
    snackExtension: ToastExtension = koinInject(),
) {
    val postId = destination.postId
    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()

    SideEffect(postId) {
        if (screenState !is ScreenState.Idle) {
            viewModel.fetch(postId)
        }
    }

    AsyncLoadContents(
        modifier = modifier,
        screenState = screenState,
        retryAction = { viewModel.fetch(postId) },
        terminate = { terminate.invoke() },
    ) { uiState ->
        val images = remember(uiState.postDetail.body, destination.articleImages) {
            uiState.postDetail.body.viewerImages(destination.articleImages).toImmutableList()
        }

        // 投稿の再取得で開始位置が範囲外になった場合は Pager を作成しない。
        if (destination.index !in images.indices) {
            val latestTerminate by rememberUpdatedState(terminate)

            LaunchedEffect(destination) { latestTerminate() }
        } else {
            PostImageScreen(
                modifier = Modifier.fillMaxSize(),
                imageIndex = destination.index,
                images = images,
                postDetail = uiState.postDetail,
                onClickDownload = {
                    scope.launch {
                        viewModel.downloadImages(uiState.postDetail.id, uiState.postDetail.title, it)
                        snackExtension.show(
                            snackbarHostState = snackbarHostState,
                            message = Res.string.queue_added,
                            label = Res.string.queue_added_action,
                            callback = { result ->
                                if (result == SnackbarResult.ActionPerformed) {
                                    navigateTo(Destination.DownloadQueue)
                                }
                            },
                        )
                    }
                },
                onTerminate = terminate,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostImageScreen(
    imageIndex: Int,
    images: ImmutableList<PostDetail.ImageItem>,
    postDetail: PostDetail,
    onClickDownload: (List<PostDetail.ImageItem>) -> Unit,
    onTerminate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(
        initialPage = imageIndex,
        pageCount = { images.size },
    )

    var isShowMenu by remember { mutableStateOf(false) }
    var isTopBarVisible by remember { mutableStateOf(true) }

    LaunchedEffect(isTopBarVisible) {
        if (isTopBarVisible) {
            delay(3.seconds)
            isTopBarVisible = false
        }
    }

    Box(modifier) {
        HorizontalPager(
            modifier = Modifier.fillMaxSize(),
            state = pagerState,
            // beyondBoundsPageCount = 1,
        ) { index ->
            val zoomState = rememberZoomableState()

            Box(Modifier.fillMaxSize()) {
                Zoomable(
                    modifier = Modifier.fillMaxSize(),
                    state = zoomState,
                    onTap = { isTopBarVisible = !isTopBarVisible },
                    onLongPress = { isShowMenu = true },
                ) {
                    PostImagePreview(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(),
                        item = images[index],
                        isViewer = true,
                        loading = { IndicatorPlaceHolder() },
                        page = GifPage(
                            isSettledPage = pagerState.settledPage == index,
                            isScrolling = pagerState.isScrollInProgress,
                        ),
                    )
                }
            }
        }

        AnimatedVisibility(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
            visible = isTopBarVisible,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PixiViewTopBar(
                modifier = Modifier.fillMaxWidth(),
                onClickActions = { isShowMenu = true },
                onClickNavigation = onTerminate,
                isTransparent = true,
            )
        }

        if (isShowMenu) {
            PostImageMenuDialog(
                onClickDownload = {
                    val image = images.getOrNull(pagerState.settledPage)

                    if (image != null) {
                        val selection = listOf(image)

                        onClickDownload(selection)
                    }
                },
                onClickAllDownload = { onClickDownload.invoke(postDetail.body.imageItems) },
                onDismissRequest = { isShowMenu = false },
            )
        }
    }
}
