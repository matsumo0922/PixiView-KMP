package me.matsumo.fanbox.core.ui.ads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** 投稿の欠落と余分な末尾広告を検出する。 */
class PostAdSlotsTest {
    @Test
    fun shortListsKeepLastPost() {
        assertEquals(
            expected = listOf(0, null, 1),
            actual = slots(2),
        )
        assertEquals(
            expected = listOf(0, null, 1, 2, 3, null, 4),
            actual = slots(5),
        )
    }

    @Test
    fun everyPostAppearsOnceInOrder() {
        for (size in 0..1000) {
            val items = slots(size)

            assertEquals(
                expected = (0 until size).toList(),
                actual = items.filterNotNull(),
            )
            assertEquals(
                expected = (1 until items.size step 4).toList(),
                actual = items.indices.filter { items[it] == null },
            )

            if (size > 0) assertNotNull(items.last())
        }
    }

    @Test
    fun privilegedListsHaveNoAds() {
        for (size in 0..1000) {
            val plan = PostAdSlots(size, true)

            assertEquals(
                expected = (0 until size).toList(),
                actual = List(plan.count, plan::postIndex),
            )
        }
    }

    private fun slots(size: Int): List<Int?> {
        val plan = PostAdSlots(size, false)

        return List(plan.count, plan::postIndex)
    }
}
