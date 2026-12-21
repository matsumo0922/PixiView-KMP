package me.matsumo.fanbox.core.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.serialization.json.Json
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.model.Destination.PostDetail.PagingType
import me.matsumo.fanbox.core.model.fanbox.PostId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** 一覧を所有する画面と詳細の寿命が異なる場合の共有と解放を検証する。 */
class PostListTest {
    private val first = ViewModelStore()
    private val second = ViewModelStore()
    private val detail = ViewModelStore()
    private val postId = PostId("a1")

    @AfterTest
    fun clearStores() {
        first.clear()
        second.clear()
        detail.clear()
    }

    @Test
    fun sameCreatorInTwoEntriesKeepsIndependentLists() {
        val original = first.create(PagingType.Creator)
        val other = second.create(PagingType.Creator)
        val destination = original.detail(postId)
        val otherDestination = other.detail(postId)

        assertNotEquals(destination.listId, otherDestination.listId)

        second.clear()

        val released = detail.acquire(otherDestination)
        val retained = detail.acquire(destination)

        assertNull(released)
        assertSame(original, retained)
    }

    @Test
    fun replacingSearchRetainsOldListOnlyUntilDetailCloses() {
        val old = first.create(PagingType.Search)
        val destination = old.detail(postId)
        val opened = detail.acquire(destination)

        val current = first.create(PagingType.Search)
        val retained = detail.acquire(destination)

        assertSame(old, opened)
        assertSame(old, retained)

        detail.clear()

        val released = second.acquire(destination)
        val latest = second.acquire(
            destination = current.detail(postId),
        )

        assertNull(released)
        assertSame(current, latest)
    }

    @Test
    fun homeAndSupportedShareOwnerButNotList() {
        val home = first.create(PagingType.Home)
        val supported = first.create(PagingType.Supported)

        val homeList = detail.acquire(
            destination = home.detail(postId),
        )
        val supportedList = detail.acquire(
            destination = supported.detail(postId),
        )

        assertSame(home, homeList)
        assertSame(supported, supportedList)
    }

    @Test
    fun restoresDestinationWithoutListIdAsStandalone() {
        val json = """{"postId":"a1","pagingType":"Creator"}"""

        val destination = Json.decodeFromString<Destination.PostDetail>(json)

        val restored = detail.acquire(destination)

        assertEquals(postId, destination.postId)
        assertNull(restored)
    }

    private fun ViewModelStore.create(type: PagingType) = PostList.create(
        owner = owner(),
        type = type,
    )

    private fun ViewModelStore.acquire(destination: Destination.PostDetail) = PostList.acquire(
        owner = owner(),
        destination = destination,
    )

    private fun ViewModelStore.owner(): Owner {
        val factory = viewModelFactory { initializer { Owner() } }

        return ViewModelProvider.create(this, factory)[Owner::class]
    }

    /** 一覧または詳細を所有する画面。 */
    private class Owner : ViewModel()
}
