package me.matsumo.fanbox.core.logs.logger

import me.matsumo.fanbox.core.logs.category.SearchLog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 検索の遅着、同じ世代の再取得、発見の失敗件数を検証する。 */
class SearchResultsTest {
    @Test
    fun referrerStableBeforeAndAfterConfirmation() {
        val history = Visits()

        history.enter("entry", "1", "PostDetail")
        assertEquals("PostDetail", history.searchOrigin("tag"))
        history.enter("entry", "2", "PostSearch")
        assertEquals("PostDetail", history.searchOrigin("tag"))
        assertEquals("PostSearch", history.searchOrigin("creator_posts"))
        history.enter("entry", "3", "PostByCreatorSearch")
        assertEquals("PostSearch", history.searchOrigin("creator_posts"))
    }

    @Test
    fun onlyCurrentResultOnce() {
        val logs = mutableListOf<SearchLog>()
        val results = SearchResults(logs::add)
        val previous = results.begin("creator")
        val current = results.begin("tag")

        previous("found")
        assertTrue(logs.isEmpty())

        current("empty")
        current("error")
        assertEquals(1, logs.size)
    }

    @Test
    fun discoveryDistinguishesFailures() {
        val failed = Result.failure<List<String>>(IllegalStateException())
        val empty = Result.success(emptyList<String>())

        assertEquals("error", discoveryResult(listOf(failed, failed, failed)))
        assertEquals("partial", discoveryResult(listOf(empty, failed, failed)))
        assertEquals("empty", discoveryResult(listOf(empty, empty, empty)))
    }
}
