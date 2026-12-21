package me.matsumo.fanbox.feature.post.detail

import me.matsumo.fanbox.core.model.fanbox.PostId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 一覧の有無と投稿位置を同時に検証する。 */
class PostDetailPagesTest {
    private val target = PostId("a1")

    @Test
    fun missingPostOpensOnlyRequestedPost() {
        val other = List(20) { PostId("b$it") }

        assertStandalone(other)
        assertStandalone(
            items = emptyList(),
        )
        assertStandalone(
            items = listOf(null),
        )
    }

    @Test
    fun keepsNeighboursAndUsesFirstMatchingPosition() {
        val items = listOf(
            null,
            PostId("a0"),
            target,
            target,
            PostId("a2"),
        )

        val pages = PostDetailPages(items, target)

        assertFalse(pages.isStandalone)
        assertEquals(2, pages.initialPage)
        assertEquals(items, pages.items)
    }

    private fun assertStandalone(items: List<PostId?>) {
        val pages = PostDetailPages(items, target)

        assertTrue(pages.isStandalone)
        assertEquals(0, pages.initialPage)
        assertEquals(1, pages.items.size)
        assertEquals(target, pages.items[pages.initialPage])
    }
}
