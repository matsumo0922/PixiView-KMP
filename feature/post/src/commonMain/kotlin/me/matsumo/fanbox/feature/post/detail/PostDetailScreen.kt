package me.matsumo.fanbox.feature.post.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import app.cash.paging.compose.LazyPagingItems
import app.cash.paging.compose.collectAsLazyPagingItems
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import com.svenjacobs.reveal.Key
import com.svenjacobs.reveal.Reveal
import com.svenjacobs.reveal.RevealOverlayArrangement
import com.svenjacobs.reveal.RevealOverlayScope
import com.svenjacobs.reveal.RevealState
import com.svenjacobs.reveal.rememberRevealState
import com.svenjacobs.reveal.shapes.balloon.Arrow
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.common.util.format
import me.matsumo.fanbox.core.model.ArticleImageOptions
import me.matsumo.fanbox.core.model.BillingReferrer
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.SimpleAlertContents
import me.matsumo.fanbox.core.model.TranslationState
import me.matsumo.fanbox.core.model.fanbox.Comment
import me.matsumo.fanbox.core.model.fanbox.CommentId
import me.matsumo.fanbox.core.model.fanbox.Cover
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.model.fanbox.CreatorId
import me.matsumo.fanbox.core.model.fanbox.MetaData
import me.matsumo.fanbox.core.model.fanbox.PageOffsetInfo
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body.Article.Block
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.queue_added
import me.matsumo.fanbox.core.resources.queue_added_action
import me.matsumo.fanbox.core.resources.reveal_post_detail_translate
import me.matsumo.fanbox.core.ui.AsyncLoadContents
import me.matsumo.fanbox.core.ui.ads.BannerAdView
import me.matsumo.fanbox.core.ui.ads.NativeAdView
import me.matsumo.fanbox.core.ui.appName
import me.matsumo.fanbox.core.ui.extensition.FadePlaceHolder
import me.matsumo.fanbox.core.ui.extensition.LocalFanboxMetadata
import me.matsumo.fanbox.core.ui.extensition.NavigatorExtension
import me.matsumo.fanbox.core.ui.extensition.OverlayText
import me.matsumo.fanbox.core.ui.extensition.ToastExtension
import me.matsumo.fanbox.core.ui.extensition.fanboxHeader
import me.matsumo.fanbox.core.ui.extensition.marquee
import me.matsumo.fanbox.core.ui.extensition.padding
import me.matsumo.fanbox.core.ui.extensition.revealByStep
import me.matsumo.fanbox.core.ui.navigation.LocalSettledPage
import me.matsumo.fanbox.core.ui.navigation.TrackPost
import me.matsumo.fanbox.core.ui.theme.bold
import me.matsumo.fanbox.core.ui.theme.center
import me.matsumo.fanbox.core.ui.view.LoadingView
import me.matsumo.fanbox.feature.post.detail.items.PostDetailBottomBar
import me.matsumo.fanbox.feature.post.detail.items.PostDetailCommentLikeButton
import me.matsumo.fanbox.feature.post.detail.items.PostDetailCreatorSection
import me.matsumo.fanbox.feature.post.detail.items.PostDetailMenuDialog
import me.matsumo.fanbox.feature.post.detail.items.PostDetailTopAppBar
import me.matsumo.fanbox.feature.post.detail.items.postDetailCardSection
import me.matsumo.fanbox.feature.post.detail.items.postDetailCommentItems
import me.matsumo.fanbox.feature.post.detail.items.postDetailItems
import me.matsumo.fanbox.feature.post.detail.items.postDetailTagsSection
import me.matsumo.fanbox.feature.post.gif.GifPage
import me.matsumo.fanbox.feature.post.gif.LocalGifList
import me.matsumo.fanbox.feature.post.gif.LocalGifPage
import me.matsumo.fanbox.feature.post.image.viewerIndex
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi

internal enum class PostDetailRevealKeys {
    Translate,
}

@OptIn(ExperimentalUuidApi::class, ExperimentalComposeUiApi::class, ExperimentalTime::class)
@Composable
internal fun PostDetailRoute(
    destination: Destination.PostDetail,
    navigateTo: (Destination) -> Unit,
    navigateToCommentDeleteDialog: (SimpleAlertContents, () -> Unit) -> Unit,
    terminate: () -> Unit,
    modifier: Modifier = Modifier,
    navigatorExtension: NavigatorExtension = koinInject(),
    viewModel: PostDetailRootViewModel = koinViewModel { parametersOf(destination) },
) {
    val postId = destination.postId
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val paging = uiState.paging.collectAsLazyPagingItems()

    val postDetailMap = remember { mutableStateMapOf<PostId, PostDetail>() }
    var currentPostId by remember { mutableStateOf(postId) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val revealState = rememberRevealState()
    val revealOverlayContainerColor = MaterialTheme.colorScheme.tertiaryContainer
    val revealOverlayContentColor = MaterialTheme.colorScheme.onTertiaryContainer

    Reveal(
        modifier = modifier,
        onOverlayClick = { scope.launch { revealState.hide() } },
        revealState = revealState,
        overlayContent = { key -> RevealOverlayContent(key, revealOverlayContainerColor, revealOverlayContentColor) },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                Column(
                    modifier = Modifier
                        .shadow(8.dp)
                        .background(MaterialTheme.colorScheme.surfaceColorAtElevation(1.dp)),
                ) {
                    if (!uiState.setting.hasPrivilege) {
                        BannerAdView(
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    PostDetailBottomBar(
                        modifier = Modifier.fillMaxWidth(),
                        postDetail = postDetailMap[currentPostId],
                        isBookmarked = uiState.bookmarkedPostIds.contains(currentPostId),
                        onCreatorClick = { navigateTo(Destination.CreatorTop(it, true)) },
                        onBookmarkClick = { isBookmarked ->
                            postDetailMap[currentPostId]?.let { viewModel.postBookmark(it.adPost(), isBookmarked) }
                        },
                    )
                }
            },
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { padding ->
            PostDetailPager(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                paging = paging,
                postId = postId,
                userScrollEnabled = uiState.setting.isUseInfinityPostDetail,
                onPageChange = { currentPostId = it },
            ) { id, page ->
                val handler = navigatorExtension.postUriHandler ?: LocalUriHandler.current

                CompositionLocalProvider(
                    LocalUriHandler provides handler,
                    LocalGifPage provides page,
                    LocalSettledPage provides (page.isSettledPage && !page.isScrolling),
                ) {
                    PostDetailView(
                        modifier = Modifier.fillMaxSize(),
                        navigatorExtension = navigatorExtension,
                        postId = id,
                        shouldShowReveal = uiState.shouldShowReveal,
                        revealState = revealState,
                        snackbarHostState = snackbarHostState,
                        navigateTo = navigateTo,
                        navigateToCommentDeleteDialog = navigateToCommentDeleteDialog,
                        onPostDetailFetch = { postDetailMap[id] = it },
                        onRevealComplete = viewModel::finishReveal,
                        terminate = terminate,
                    )
                }
            }
        }
    }
}

@Composable
private fun PostDetailPager(
    paging: LazyPagingItems<PostId>,
    postId: PostId,
    userScrollEnabled: Boolean,
    onPageChange: (PostId) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PostId, GifPage) -> Unit,
) {
    val currentOnPageChange by rememberUpdatedState(onPageChange)
    val snapshot = paging.itemSnapshotList

    if (snapshot.isEmpty() && paging.loadState.refresh is LoadState.Loading) {
        LoadingView(modifier)
    } else {
        val pages = remember(snapshot, postId) { PostDetailPages(snapshot, postId) }
        // 単独表示と一覧表示が切り替わるときは、前の表示位置を新しい一覧に適用しない。
        val pagerState = key(pages.isStandalone) {
            rememberPagerState(
                initialPage = pages.initialPage,
            ) { pages.items.size }
        }

        LaunchedEffect(pagerState, pages) {
            snapshotFlow { pages.items.getOrNull(pagerState.currentPage) }.collect { id ->
                if (id != null) currentOnPageChange(id)
            }
        }

        HorizontalPager(
            modifier = modifier,
            state = pagerState,
            // 同じ投稿が複数回現れるため、未取得のページも含めて位置で区別する。
            key = { index -> "${pages.items.getOrNull(index)?.value.orEmpty()}-$index" },
            userScrollEnabled = userScrollEnabled,
        ) { index ->
            // Paging に表示位置を伝えて追加取得を促す。単独表示では別の一覧にアクセスしない。
            if (!pages.isStandalone && index in 0 until paging.itemCount) paging[index]

            pages.items.getOrNull(index)?.let { id ->
                val page = GifPage(
                    isSettledPage = pagerState.settledPage == index,
                    isScrolling = pagerState.isScrollInProgress,
                )

                content(id, page)
            }
        }
    }
}

private fun PostDetailUiState.articleImageOptions(showAdultContent: Boolean?): ArticleImageOptions {
    val hideImageBlocks = !setting.isAllowedShowAdultContents && showAdultContent == false && postDetail.hasAdultContent

    return ArticleImageOptions(
        isAutoImagePreview = setting.isAutoImagePreview,
        hideImageBlocks = hideImageBlocks,
    )
}

@Composable
private fun PostDetailView(
    navigatorExtension: NavigatorExtension,
    postId: PostId,
    shouldShowReveal: Boolean,
    revealState: RevealState,
    snackbarHostState: SnackbarHostState,
    navigateTo: (Destination) -> Unit,
    navigateToCommentDeleteDialog: (SimpleAlertContents, () -> Unit) -> Unit,
    onPostDetailFetch: (PostDetail) -> Unit,
    onRevealComplete: () -> Unit,
    terminate: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PostDetailViewModel = koinViewModel(key = postId.value) {
        parametersOf(postId)
    },
    snackExtension: ToastExtension = koinInject(),
) {
    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val followStates by viewModel.followStates.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    AsyncLoadContents(
        modifier = modifier,
        screenState = screenState,
        retryAction = viewModel::fetch,
        terminate = { terminate.invoke() },
    ) { uiState ->
        if ((screenState as? ScreenState.Idle)?.data === uiState) TrackPost(uiState.postDetail)

        val articleImages = uiState.articleImageOptions(LocalFanboxMetadata.current.context?.user?.showAdultContent)

        PostDetailScreen(
            modifier = Modifier.fillMaxSize(),
            articleImages = articleImages,
            revealState = revealState,
            shouldShowReveal = shouldShowReveal,
            postDetail = uiState.postDetail,
            comments = uiState.comments,
            creatorDetail = uiState.creatorDetail,
            isFollowed = uiState.creatorDetail.isFollowedIn(followStates),
            setting = uiState.setting,
            metaData = uiState.metaData,
            bookmarkedPostIds = uiState.bookmarkedPostIds.toImmutableList(),
            bodyTransState = uiState.bodyTransState,
            commentsTransState = uiState.commentsTransState,
            onClickBodyTranslate = viewModel::translate,
            onClickCommentsTranslate = viewModel::translate,
            onClickPost = { navigateTo(Destination.PostDetail(it, Destination.PostDetail.PagingType.Unknown)) },
            onClickPostLike = {
                viewModel.postLike(it)
            },
            onClickPostBookmark = viewModel::postBookmark,
            onClickCommentLoadMore = viewModel::loadMoreComment,
            onClickCommentLike = {
                viewModel.commentLike(it)
            },
            onClickCommentReply = { body, parent, root ->
                viewModel.commentReply(postId, body, parent, root)
            },
            onClickCommentDelete = {
                navigateToCommentDeleteDialog.invoke(SimpleAlertContents.CommentDelete) {
                    viewModel.commentDelete(postId, it)
                }
            },
            onClickTag = { tag ->
                uiState.postDetail.user?.creatorId?.let { creatorId ->
                    navigateTo(Destination.PostSearch(creatorId, null, tag))
                }
            },
            onClickCreator = { navigateTo(Destination.CreatorTop(it, false)) },
            onClickImage = { item ->
                val index = uiState.postDetail.body.viewerIndex(item, articleImages)

                if (index != null) {
                    val destination = Destination.PostImage(
                        postId = postId,
                        index = index,
                        articleImages = articleImages,
                    )

                    navigateTo(destination)
                }
            },
            onClickFile = {
                scope.launch {
                    viewModel.downloadFiles(uiState.postDetail.id, uiState.postDetail.title, listOf(it))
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
            onClickDownloadImages = {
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
            onClickCreatorPosts = { navigateTo(Destination.CreatorTop(it, true)) },
            onClickCreatorPlans = { navigateTo(Destination.CreatorTop(it, false)) },
            onClickFollow = viewModel::follow,
            onClickUnfollow = viewModel::unfollow,
            onClickOpenBrowser = navigatorExtension::navigateToExternalWebPage,
            onClickBillingPlus = { navigateTo(Destination.BillingPlusBottomSheet(it)) },
            onRevealComplete = onRevealComplete,
            onTerminate = terminate,
        )

        SideEffect(uiState.messageToast) {
            uiState.messageToast?.let { scope.launch { snackExtension.show(snackbarHostState, it) } }
            viewModel.consumeToast()
        }

        SideEffect(uiState.postDetail) {
            onPostDetailFetch.invoke(uiState.postDetail)
        }
    }
}

@Composable
private fun PostDetailScreen(
    revealState: RevealState,
    articleImages: ArticleImageOptions,
    postDetail: PostDetail,
    comments: PageOffsetInfo<Comment>,
    creatorDetail: CreatorDetail,
    isFollowed: Boolean,
    bookmarkedPostIds: ImmutableList<PostId>,
    setting: Setting,
    metaData: MetaData,
    bodyTransState: TranslationState<PostDetail>,
    commentsTransState: TranslationState<PageOffsetInfo<Comment>>,
    shouldShowReveal: Boolean,
    onClickBodyTranslate: (PostDetail) -> Unit,
    onClickCommentsTranslate: (PageOffsetInfo<Comment>) -> Unit,
    onClickPost: (PostId) -> Unit,
    onClickPostLike: (PostId) -> Unit,
    onClickPostBookmark: (Post, Boolean) -> Unit,
    onClickCommentLoadMore: (PostId, Int) -> Unit,
    onClickCommentLike: (CommentId) -> Unit,
    onClickCommentReply: (String, CommentId, CommentId) -> Unit,
    onClickCommentDelete: (CommentId) -> Unit,
    onClickTag: (String) -> Unit,
    onClickCreator: (CreatorId) -> Unit,
    onClickImage: (PostDetail.ImageItem) -> Unit,
    onClickFile: (PostDetail.FileItem) -> Unit,
    onClickDownloadImages: (List<PostDetail.ImageItem>) -> Unit,
    onClickCreatorPosts: (CreatorId) -> Unit,
    onClickCreatorPlans: (CreatorId) -> Unit,
    onClickFollow: (UserId) -> Unit,
    onClickUnfollow: (UserId) -> Unit,
    onClickOpenBrowser: (String) -> Unit,
    onClickBillingPlus: (BillingReferrer) -> Unit,
    onRevealComplete: () -> Unit,
    onTerminate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberLazyListState()

    var isShowMenu by remember { mutableStateOf(false) }
    var isPostLiked by rememberSaveable(postDetail.isLiked) { mutableStateOf(postDetail.isLiked) }
    val isBookmarked by remember(bookmarkedPostIds) { mutableStateOf(bookmarkedPostIds.contains(postDetail.id)) }

    var isShowCommentEditor by remember { mutableStateOf(false) }
    var latestComment by remember { mutableStateOf("") }

    SideEffect(comments) {
        if (isShowCommentEditor) {
            val commentItems = comments.contents.flatMap { comment -> listOf(comment) + comment.replies }
            isShowCommentEditor = !commentItems.any { comment ->
                comment.user?.name == metaData.context?.user?.name && comment.body == latestComment
            }
        }
    }

    if (shouldShowReveal) {
        LaunchedEffect(shouldShowReveal) {
            delay(500.milliseconds)
            revealState.revealByStep(
                keys = listOf(PostDetailRevealKeys.Translate),
                onCompleted = onRevealComplete,
            )
        }
    }

    val isShowHeader = postDetail.body.shouldShowHeader()

    PostDetailViewport(
        modifier = modifier,
        state = state,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(bottom = 128.dp),
        ) {
            if (isShowHeader) {
                item {
                    PostDetailHeader(
                        modifier = Modifier
                            .padding(bottom = 16.dp)
                            .fillMaxWidth(),
                        post = postDetail,
                    )
                }
            }

            postDetailItems(
                articleImages = articleImages,
                post = postDetail,
                setting = setting,
                bookmarkedPostIds = bookmarkedPostIds,
                onClickCreator = onClickCreator,
                onClickPost = onClickPost,
                onClickPostLike = onClickPostLike,
                onClickPostBookmark = onClickPostBookmark,
                onClickImage = onClickImage,
                onClickFile = onClickFile,
                onClickDownload = onClickDownloadImages,
            )

            postDetailTagsSection(
                tags = postDetail.tags.toImmutableList(),
                onClickTag = onClickTag,
            )

            item {
                PostDetailCommentLikeButton(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, top = 16.dp)
                        .fillMaxWidth(),
                    isLiked = isPostLiked,
                    isBookmarked = isBookmarked,
                    likeCount = postDetail.likeCount,
                    commentCount = postDetail.commentCount,
                    onClickLike = {
                        isPostLiked = true
                        onClickPostLike.invoke(postDetail.id)
                    },
                    onClickBookmark = {
                        onClickPostBookmark.invoke(postDetail.adPost(), !isBookmarked)
                    },
                )
            }

            postDetailCardSection(
                postDetail = postDetail,
                onClickCreatorPlans = onClickCreatorPlans,
                onClickDownloadImages = onClickDownloadImages,
            )

            if (!setting.hasPrivilege) {
                item {
                    NativeAdView(
                        modifier = Modifier
                            .padding(horizontal = 16.dp, top = 16.dp)
                            .fillMaxWidth(),
                        key = "post-detail-${creatorDetail.creatorId.value}",
                    )
                }
            }

            item {
                PostDetailCreatorSection(
                    modifier = Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth(),
                    postDetail = postDetail,
                    creatorDetail = creatorDetail,
                    isFollowed = isFollowed,
                    onClickCreator = { onClickCreatorPosts.invoke(it) },
                    onClickFollow = onClickFollow,
                    onClickUnfollow = onClickUnfollow,
                    onClickSupporting = onClickOpenBrowser,
                )
            }

            postDetailCommentItems(
                postDetail = postDetail,
                comments = comments,
                metaData = metaData,
                commentsTransState = commentsTransState,
                isShowCommentEditor = isShowCommentEditor,
                onClickLoadMore = onClickCommentLoadMore,
                onClickCommentLike = onClickCommentLike,
                onClickCommentReply = { body, parent, root ->
                    latestComment = body
                    onClickCommentReply.invoke(body, parent, root)
                },
                onClickCommentDelete = onClickCommentDelete,
                onClickShowCommentEditor = { isShowCommentEditor = it },
                onClickTranslate = {
                    if (setting.hasPrivilege) {
                        onClickCommentsTranslate.invoke(it)
                    } else {
                        onClickBillingPlus.invoke(BillingReferrer.COMMENT_TRANSLATE)
                    }
                },
            )
        }

        PostDetailTopAppBar(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
            state = state,
            revealState = revealState,
            postDetail = postDetail,
            bodyTransState = bodyTransState,
            isShowHeader = isShowHeader,
            onClickNavigateUp = onTerminate,
            onClickTranslate = {
                if (setting.hasPrivilege) {
                    onClickBodyTranslate.invoke(postDetail)
                } else {
                    onClickBillingPlus.invoke(BillingReferrer.POST_TRANSLATE)
                }
            },
            onClickMenu = { isShowMenu = true },
        )
    }

    if (isShowMenu) {
        PostDetailMenuDialog(
            onClickOpenBrowser = { onClickOpenBrowser.invoke(postDetail.browserUrl) },
            onClickAllDownload = { onClickDownloadImages.invoke(postDetail.body.imageItems) },
            onDismissRequest = { isShowMenu = false },
        )
    }
}

@Composable
private fun PostDetailViewport(
    state: LazyListState,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalGifList provides state) {
        Box(
            modifier = modifier,
            content = content,
        )
    }
}

@OptIn(ExperimentalTime::class)
@Composable
private fun PostDetailHeader(
    post: PostDetail,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        if (post.coverImageUrl != null) {
            SubcomposeAsyncImage(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4 / 3f),
                model = ImageRequest.Builder(LocalPlatformContext.current)
                    .fanboxHeader()
                    .data(post.coverImageUrl)
                    .build(),
                loading = {
                    FadePlaceHolder()
                },
                contentScale = ContentScale.Crop,
                contentDescription = null,
            )
        } else {
            FileThumbnail(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4 / 3f),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4 / 3f)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface))),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .marquee(),
                text = post.title,
                style = MaterialTheme.typography.headlineSmall.center().bold(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                text = post.publishedDatetime.format("yyyy/MM/dd HH:mm"),
                style = MaterialTheme.typography.bodyMedium.center(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FileThumbnail(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color.DarkGray)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(
            space = 16.dp,
            alignment = Alignment.CenterVertically,
        ),
    ) {
        Icon(
            modifier = Modifier.size(48.dp),
            imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
            tint = Color.White,
            contentDescription = null,
        )
    }
}

@Composable
private fun RevealOverlayScope.RevealOverlayContent(
    key: Key,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    when (key) {
        PostDetailRevealKeys.Translate -> {
            OverlayText(
                modifier = modifier.align(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = RevealOverlayArrangement.Bottom,
                ),
                text = stringResource(Res.string.reveal_post_detail_translate, appName),
                arrow = Arrow.top(horizontalAlignment = Alignment.End),
                containerColor = containerColor,
                contentColor = contentColor,
            )
        }
    }
}

private fun PostDetail.adPost(): Post = Post(
    id = id,
    title = title,
    excerpt = excerpt,
    cover = Cover(
        url = coverImageUrl ?: body.imageItems.firstOrNull()?.thumbnailUrl.orEmpty(),
        type = "From Detail",
    ),
    hasAdultContent = hasAdultContent,
    isLiked = isLiked,
    isRestricted = isRestricted,
    likeCount = likeCount,
    commentCount = commentCount,
    updatedDatetime = updatedDatetime,
    publishedDatetime = publishedDatetime,
    feeRequired = feeRequired,
    user = user,
    tags = tags,
)

private fun Body.shouldShowHeader(): Boolean = when (this) {
    is Body.Article -> blocks.firstOrNull() !is Block.Image
    is Body.Image -> false
    is Body.File, is Body.Text, is Body.Video, is Body.Html, is Body.Unknown -> true
}
