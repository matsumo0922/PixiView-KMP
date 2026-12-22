package me.matsumo.fanbox.core.repository.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.repository.FanboxRepository

class SearchCreatorsPagingSource(
    private val fanboxRepository: FanboxRepository,
    private val query: String,
    private val onResult: (String) -> Unit,
) : PagingSource<Int, CreatorDetail>() {

    override val keyReuseSupported: Boolean = true

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, CreatorDetail> = suspendRunCatching {
        fanboxRepository.getCreatorFromQuery(query, params.key ?: 0)
    }.fold(
        onSuccess = {
            if (params is LoadParams.Refresh) onResult(if (it.contents.isEmpty()) "empty" else "found")

            LoadResult.Page(
                data = it.contents,
                nextKey = it.nextPage,
                prevKey = null,
            )
        },
        onFailure = {
            if (params is LoadParams.Refresh) onResult("error")

            LoadResult.Error(it)
        },
    )

    override fun getRefreshKey(state: PagingState<Int, CreatorDetail>): Int? = null
}
