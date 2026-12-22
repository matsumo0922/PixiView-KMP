package me.matsumo.fanbox.feature.post.search.common

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.logs.logger.SearchResults
import me.matsumo.fanbox.core.model.Destination.PostDetail.PagingType
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.model.fanbox.CreatorId
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.Tag
import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.ui.extensition.emptyPaging
import me.matsumo.fanbox.core.ui.navigation.PostList

class PostSearchViewModel(private val settingRepository: SettingRepository, private val fanboxRepository: FanboxRepository) : ViewModel() {

    /** userId ごとの最後に分かったフォロー状態。 */
    val followStates = fanboxRepository.followStates

    private val _uiState = MutableStateFlow(
        PostSearchUiState(
            query = "",
            setting = Setting.default(),
            bookmarkedPosts = emptyList(),
            suggestTags = emptyList(),
            creatorPaging = emptyPaging(),
            tagPaging = PostList.create(this, PagingType.Search),
            postPaging = emptyPaging(),
        ),
    )

    val uiState = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingRepository.setting.collectLatest { data ->
                _uiState.value = uiState.value.copy(setting = data)
            }
        }

        viewModelScope.launch {
            fanboxRepository.bookmarkedPostsIds.collectLatest { data ->
                _uiState.value = uiState.value.copy(bookmarkedPosts = data)
            }
        }
    }

    private val results = SearchResults()
    private var searchJob: Job? = null

    fun search(query: PostSearchQuery) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch { performSearch(query) }
    }

    private suspend fun performSearch(query: PostSearchQuery) {
        val type = if (query.mode == PostSearchMode.Tag) "tag" else "creator"
        val finish = results.begin(type)

        suspendRunCatching {
            updateSearchQuery(query)
            updateSearchResults(query, finish)
        }.onFailure {
            finish("error")
            clearSearchResults()
        }
    }

    private suspend fun updateSearchQuery(query: PostSearchQuery) {
        _uiState.value = uiState.value.copy(
            query = buildQuery(query),
            setting = settingRepository.setting.first(),
        )
    }

    private suspend fun updateSearchResults(query: PostSearchQuery, finish: (String) -> Unit) {
        when (query.mode) {
            PostSearchMode.Creator -> {
                _uiState.value = uiState.value.copy(
                    suggestTags = fanboxRepository.getTagFromQuery(query.creatorQuery.orEmpty()),
                    creatorPaging = fanboxRepository.getCreatorsFromQueryPager(
                        query = query.creatorQuery.orEmpty(),
                        onResult = finish,
                    ),
                )
            }

            PostSearchMode.Tag -> {
                _uiState.value = uiState.value.copy(
                    tagPaging = PostList.create(
                        owner = this@PostSearchViewModel,
                        type = PagingType.Search,
                        source = fanboxRepository.getPostsFromQueryPager(
                            query = query.tag.orEmpty(),
                            creatorId = query.creatorId,
                            onResult = finish,
                        ),
                    ),
                )
            }

            else -> clearSearchResults()
        }
    }

    private fun clearSearchResults() {
        _uiState.value = uiState.value.copy(
            creatorPaging = emptyPaging(),
            tagPaging = PostList.create(this, PagingType.Search),
            postPaging = emptyPaging(),
        )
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
}

@Stable
data class PostSearchUiState(
    val query: String,
    val setting: Setting,
    val bookmarkedPosts: List<PostId>,
    val suggestTags: List<Tag>,
    val creatorPaging: Flow<PagingData<CreatorDetail>>,
    val tagPaging: PostList,
    val postPaging: Flow<PagingData<Post>>,
)

enum class PostSearchMode {
    Creator,
    Tag,
    Post,
    Unknown,
}

/** 投稿検索のモードと検索条件。 */
@Immutable
@Serializable
data class PostSearchQuery(
    val mode: PostSearchMode,
    val creatorId: CreatorId?,
    val creatorQuery: String?,
    val postQuery: String?,
    val tag: String?,
)
