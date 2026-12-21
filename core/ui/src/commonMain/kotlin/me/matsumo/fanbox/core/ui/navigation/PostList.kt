package me.matsumo.fanbox.core.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.Destination.PostDetail.PagingType
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.ui.extensition.emptyPaging
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * 一覧の生成ごとに発行する ID で投稿詳細と共有する。登録・参照・解放はメインスレッドで行う。
 * 同じ画面で検索条件が変わっても、表示中の詳細が参照する間は元の一覧のページ取得を継続する。
 */
@OptIn(ExperimentalUuidApi::class)
class PostList private constructor(
    private val type: PagingType,
    source: Flow<PagingData<Post>>,
) {
    private val id = Uuid.random().toString()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var owners = 0

    val paging = source.cachedIn(scope)

    fun detail(postId: PostId) = Destination.PostDetail(
        postId = postId,
        pagingType = type,
        listId = id,
    )

    private fun retain(owner: ViewModel) {
        val reference = AutoCloseable { release() }

        owners++
        owner.addCloseable("PostList.$type", reference)
    }

    private fun release() {
        owners--

        if (owners != 0) return

        lists.remove(id)
        scope.cancel()
    }

    companion object {
        private val lists = mutableMapOf<String, PostList>()

        /** 同じ ViewModel の同種の一覧を置換すると、addCloseable が前の参照を解放する。 */
        fun create(
            owner: ViewModel,
            type: PagingType,
            source: Flow<PagingData<Post>> = emptyPaging(),
        ): PostList {
            val list = PostList(type, source)

            lists[list.id] = list
            list.retain(owner)

            return list
        }

        /** 復元時に元の一覧が失われている場合は単独表示を選択できるよう null を返す。 */
        fun acquire(owner: ViewModel, destination: Destination.PostDetail): PostList? {
            val list = lists[destination.listId] ?: return null

            if (list.type != destination.pagingType) return null

            list.retain(owner)

            return list
        }
    }
}
