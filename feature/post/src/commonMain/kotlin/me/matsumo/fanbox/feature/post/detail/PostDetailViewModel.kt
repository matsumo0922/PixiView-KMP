package me.matsumo.fanbox.feature.post.detail

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.text.intl.Locale
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.aakira.napier.Napier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.common.util.recordException
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.category.PopLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.TranslationState
import me.matsumo.fanbox.core.model.fanbox.Comment
import me.matsumo.fanbox.core.model.fanbox.CommentId
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.model.fanbox.MetaData
import me.matsumo.fanbox.core.model.fanbox.PageOffsetInfo
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fanbox.core.model.popRequiredErrorOrNull
import me.matsumo.fanbox.core.model.toScreenStateError
import me.matsumo.fanbox.core.model.updateWhenIdle
import me.matsumo.fanbox.core.repository.DownloadPostsRepository
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.repository.TranslationRepository
import me.matsumo.fanbox.core.repository.pop.PopFallbackCookieApplyResult
import me.matsumo.fanbox.core.repository.pop.PopFallbackOutcome
import me.matsumo.fanbox.core.repository.pop.PopFallbackSheetResult
import me.matsumo.fanbox.core.repository.pop.popLabel
import me.matsumo.fanbox.core.resources.Res
import me.matsumo.fanbox.core.resources.error_network
import me.matsumo.fanbox.core.resources.error_pop_account_mismatch_description
import me.matsumo.fanbox.core.resources.error_pop_account_mismatch_title
import me.matsumo.fanbox.core.resources.error_pop_required_description
import me.matsumo.fanbox.core.resources.error_pop_required_title
import me.matsumo.fanbox.core.resources.error_pop_verify_button
import me.matsumo.fanbox.core.resources.post_detail_comment_comment_failed
import me.matsumo.fanbox.core.resources.post_detail_comment_commented
import me.matsumo.fanbox.core.resources.post_detail_comment_delete_failed
import me.matsumo.fanbox.core.resources.post_detail_comment_delete_success
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import org.jetbrains.compose.resources.StringResource
import kotlin.time.Duration.Companion.milliseconds

// 記事・コメント・翻訳・ブックマークの画面イベントから、同じ記事詳細の ScreenState を更新する。
@Suppress("TooManyFunctions")
class PostDetailViewModel(
    private val postId: PostId,
    private val settingRepository: SettingRepository,
    private val fanboxRepository: FanboxRepository,
    private val translationRepository: TranslationRepository,
    private val downloadPostsRepository: DownloadPostsRepository,
) : ViewModel() {

    private val _screenState = MutableStateFlow<ScreenState<PostDetailUiState>>(ScreenState.Loading)
    val screenState = _screenState.asStateFlow()

    private val _popState = MutableStateFlow(PostDetailPopState())
    val popState = _popState.asStateFlow()

    /** userId ごとの最後に分かったフォロー状態。 */
    val followStates = fanboxRepository.followStates

    init {
        fetch()

        viewModelScope.launch {
            settingRepository.setting.collectLatest { data ->
                _screenState.updateWhenIdle { it.copy(setting = data) }
            }
        }

        viewModelScope.launch {
            fanboxRepository.bookmarkedPostsIds.collectLatest { bookmarkedPostsIds ->
                _screenState.updateWhenIdle {
                    it.copy(bookmarkedPostIds = bookmarkedPostsIds)
                }
            }
        }
    }

    fun fetch() {
        viewModelScope.launch {
            fetchDetail()
        }
    }

    fun openPopVerificationSheet() {
        viewModelScope.launch { prepareAndOpenPopVerificationSheet() }
    }

    private suspend fun prepareAndOpenPopVerificationSheet() {
        val requiredError = _popState.value.requiredError ?: return
        val cookies = suspendRunCatching { fanboxRepository.getCookieSnapshot() }
            .onFailure { failure ->
                Napier.w(failure) { "Failed to read cookie snapshot before opening PoP fallback sheet." }
                recordException(failure)
            }
            .getOrDefault(emptyList())
            .toImmutableList()
        val expectedUserId = suspendRunCatching {
            fanboxRepository.getMetadata().context?.user?.userId
        }.getOrNull()

        _popState.value = PostDetailPopState(
            requiredError = requiredError,
            isSheetOpen = true,
            initialCookies = cookies,
            expectedUserId = expectedUserId,
        )
    }

    fun onPopVerificationComplete(sheetResult: PopFallbackSheetResult) {
        viewModelScope.launch { handlePopVerificationComplete(sheetResult) }
    }

    private suspend fun handlePopVerificationComplete(sheetResult: PopFallbackSheetResult) {
        val currentPopState = _popState.value
        val requiredError = currentPopState.requiredError ?: return
        _popState.value = currentPopState.copy(isSheetOpen = false)

        if (!sheetResult.report.isFallbackSucceeded) {
            fanboxRepository.reportPopFallbackCompleted(
                requiredError = requiredError,
                report = sheetResult.report,
                reloadStatus = "none",
            )
            return
        }

        val applyResult = suspendRunCatching {
            fanboxRepository.applyPopFallbackCookies(
                webViewCookies = sheetResult.cookies,
                expectedUserId = currentPopState.expectedUserId,
                viaLogin = sheetResult.report.viaLogin,
            )
        }.getOrDefault(PopFallbackCookieApplyResult.Unchanged)

        when (applyResult) {
            PopFallbackCookieApplyResult.AccountMismatch -> {
                handlePopAccountMismatch(requiredError, sheetResult)
                return
            }

            PopFallbackCookieApplyResult.VerificationFailed -> {
                fanboxRepository.reportPopFallbackCompleted(
                    requiredError = requiredError,
                    report = sheetResult.report.copy(
                        outcome = PopFallbackOutcome.VerificationFailed,
                        isCookieChanged = false,
                    ),
                    reloadStatus = "none",
                )
                return
            }

            PopFallbackCookieApplyResult.Applied,
            PopFallbackCookieApplyResult.Unchanged,
            -> Unit
        }

        val reloadStatus = fetchDetail()

        fanboxRepository.reportPopFallbackCompleted(
            requiredError = requiredError,
            report = sheetResult.report.copy(isCookieChanged = applyResult == PopFallbackCookieApplyResult.Applied),
            reloadStatus = reloadStatus,
        )
    }

    private fun handlePopAccountMismatch(
        requiredError: FanboxPopError,
        sheetResult: PopFallbackSheetResult,
    ) {
        _screenState.value = ScreenState.Error(
            title = Res.string.error_pop_account_mismatch_title,
            message = Res.string.error_pop_account_mismatch_description,
            retryTitle = Res.string.error_pop_verify_button,
        )
        fanboxRepository.reportPopFallbackCompleted(
            requiredError = requiredError,
            report = sheetResult.report.copy(
                outcome = PopFallbackOutcome.AccountMismatch,
                isCookieChanged = false,
            ),
            reloadStatus = "none",
        )
    }

    private suspend fun fetchDetail(): String {
        _screenState.value = ScreenState.Loading

        return suspendRunCatching {
            val postDetail = fanboxRepository.getPostDetail(postId)
            val creatorDetail = fanboxRepository.getCreatorDetailCached(postDetail.user!!.creatorId!!)
            val comments = runCatching { fanboxRepository.getPostComment(postId) }
                .onFailure { recordException(it) }
                .getOrElse { PageOffsetInfo(emptyList(), null) }

            PostDetailUiState(
                setting = settingRepository.setting.first(),
                metaData = fanboxRepository.getMetadata(),
                bookmarkedPostIds = fanboxRepository.bookmarkedPostsIds.first(),
                postDetail = postDetail,
                creatorDetail = creatorDetail,
                comments = comments,
            )
        }.fold(
            onSuccess = { uiState ->
                _popState.value = PostDetailPopState()
                _screenState.value = ScreenState.Idle(uiState)
                "succeeded"
            },
            onFailure = ::handleFetchFailure,
        )
    }

    private fun handleFetchFailure(failure: Throwable): String {
        val popError = failure.popRequiredErrorOrNull()
        if (popError != null) {
            _popState.value = PostDetailPopState(requiredError = popError)
            PopLog.requiredShown(endpoint = "post.info", required = popError.popLabel()).send()
            _screenState.value = ScreenState.Error(
                title = Res.string.error_pop_required_title,
                message = Res.string.error_pop_required_description,
                retryTitle = Res.string.error_pop_verify_button,
            )
            return "pop_required"
        }

        _popState.value = PostDetailPopState()
        _screenState.value = failure.toScreenStateError()
        return "failed"
    }

    fun translate(postDetail: PostDetail) {
        viewModelScope.launch {
            (screenState.value as? ScreenState.Idle)?.also { data ->
                if (data.data.bodyTransState is TranslationState.Translated) return@launch

                _screenState.updateWhenIdle { it.copy(bodyTransState = TranslationState.Loading) }

                val bodyTransState = suspendRunCatching {
                    translationRepository.translate(postDetail, Locale(data.data.setting.translateLanguage))
                }.onSuccess {
                    _screenState.value = ScreenState.Loading
                    delay(500.milliseconds)
                }.fold(
                    onSuccess = { TranslationState.Translated(it) },
                    onFailure = { TranslationState.None },
                )

                _screenState.value = ScreenState.Idle(
                    data.data.copy(
                        postDetail = (bodyTransState as? TranslationState.Translated)?.data ?: data.data.postDetail,
                        bodyTransState = bodyTransState,
                        messageToast = Res.string.error_network.takeIf { bodyTransState is TranslationState.None },
                    ),
                )
            }
        }
    }

    fun translate(comments: PageOffsetInfo<Comment>) {
        viewModelScope.launch {
            (screenState.value as? ScreenState.Idle)?.also { data ->
                _screenState.updateWhenIdle { it.copy(commentsTransState = TranslationState.Loading) }

                val commentsTransState = suspendRunCatching {
                    translationRepository.translate(comments, Locale(data.data.setting.translateLanguage))
                }.fold(
                    onSuccess = { TranslationState.Translated(it) },
                    onFailure = { TranslationState.None },
                )

                _screenState.value = ScreenState.Loading
                _screenState.value = ScreenState.Idle(
                    data.data.copy(
                        comments = (commentsTransState as? TranslationState.Translated)?.data ?: data.data.comments,
                        commentsTransState = commentsTransState,
                        messageToast = Res.string.error_network.takeIf { commentsTransState is TranslationState.None },
                    ),
                )
            }
        }
    }

    fun postLike(postId: PostId) {
        viewModelScope.launch {
            suspendRunCatching {
                fanboxRepository.likePost(postId)
            }
        }
    }

    fun postBookmark(post: Post, isBookmarked: Boolean) {
        viewModelScope.launch {
            suspendRunCatching {
                if (isBookmarked) {
                    fanboxRepository.bookmarkPost(post)
                } else {
                    fanboxRepository.unbookmarkPost(post)
                }
            }
        }
    }

    fun loadMoreComment(postId: PostId, offset: Int) {
        viewModelScope.launch {
            suspendRunCatching {
                val comments = fanboxRepository.getPostComment(postId, offset)

                _screenState.updateWhenIdle {
                    it.copy(
                        comments = PageOffsetInfo(
                            contents = it.comments.contents + comments.contents,
                            offset = comments.offset,
                        ),
                    )
                }
            }
        }
    }

    fun commentLike(commentId: CommentId) {
        viewModelScope.launch {
            suspendRunCatching {
                fanboxRepository.likeComment(commentId)
            }
        }
    }

    fun commentReply(
        postId: PostId,
        body: String,
        parentFanboxCommentId: CommentId,
        rootFanboxCommentId: CommentId,
    ) {
        viewModelScope.launch {
            (screenState.value as? ScreenState.Idle)?.also { data ->
                _screenState.value = suspendRunCatching {
                    fanboxRepository.addComment(postId, body, rootFanboxCommentId, parentFanboxCommentId)
                    fanboxRepository.getPostComment(postId)
                }.fold(
                    onSuccess = {
                        ScreenState.Idle(
                            data.data.copy(
                                comments = it,
                                messageToast = Res.string.post_detail_comment_commented,
                            ),
                        )
                    },
                    onFailure = {
                        ScreenState.Idle(
                            data.data.copy(
                                messageToast = Res.string.post_detail_comment_comment_failed,
                            ),
                        )
                    },
                )
            }
        }
    }

    fun commentDelete(postId: PostId, commentId: CommentId) {
        viewModelScope.launch {
            (screenState.value as? ScreenState.Idle)?.also { data ->
                _screenState.value = suspendRunCatching {
                    fanboxRepository.deleteComment(commentId)
                    fanboxRepository.getPostComment(postId)
                }.fold(
                    onSuccess = {
                        ScreenState.Idle(
                            data.data.copy(
                                comments = it,
                                messageToast = Res.string.post_detail_comment_delete_success,
                            ),
                        )
                    },
                    onFailure = {
                        ScreenState.Idle(
                            data.data.copy(
                                messageToast = Res.string.post_detail_comment_delete_failed,
                            ),
                        )
                    },
                )
            }
        }
    }

    fun follow(creatorUserId: UserId) {
        viewModelScope.launch {
            suspendRunCatching { fanboxRepository.followCreator(creatorUserId) }
        }
    }

    fun unfollow(creatorUserId: UserId) {
        viewModelScope.launch {
            suspendRunCatching { fanboxRepository.unfollowCreator(creatorUserId) }
        }
    }

    fun consumeToast() {
        viewModelScope.launch {
            (screenState.value as? ScreenState.Idle)?.also { data ->
                _screenState.value = ScreenState.Idle(data.data.copy(messageToast = null))
            }
        }
    }

    fun downloadImages(
        postId: PostId,
        title: String,
        imageItems: List<PostDetail.ImageItem>,
    ) {
        downloadPostsRepository.requestDownloadImages(postId, title, imageItems)
    }

    fun downloadFiles(
        postId: PostId,
        title: String,
        fileItems: List<PostDetail.FileItem>,
    ) {
        downloadPostsRepository.requestDownloadFiles(postId, title, fileItems)
    }
}

@Stable
data class PostDetailUiState(
    val setting: Setting,
    val metaData: MetaData,
    val bookmarkedPostIds: List<PostId>,
    val creatorDetail: CreatorDetail,
    val postDetail: PostDetail,
    val comments: PageOffsetInfo<Comment>,
    val bodyTransState: TranslationState<PostDetail> = TranslationState.None,
    val commentsTransState: TranslationState<PageOffsetInfo<Comment>> = TranslationState.None,
    val messageToast: StringResource? = null,
)

/** 投稿詳細画面で表示する PoP 認証エラーと WebView シートの状態。 */
@Immutable
data class PostDetailPopState(
    val requiredError: FanboxPopError? = null,
    val isSheetOpen: Boolean = false,
    val initialCookies: ImmutableList<FanboxCookieRecord> = persistentListOf(),
    val expectedUserId: UserId? = null,
)
