package me.matsumo.fanbox.core.repository

import me.matsumo.fanbox.core.logs.category.PostsLog
import kotlin.test.Test
import kotlin.test.assertEquals

/** 一括保存は全 request の完了後に一度だけ集計する。 */
class DownloadOperationTest {
    @Test
    fun terminalOnlyAfterLastRequest() {
        val logs = mutableListOf<PostsLog>()
        val operation = DownloadOperation(
            count = 2,
            source = "creator_bulk",
            emit = logs::add,
        )

        operation.request("whole_post")
        operation.finish(DownloadOutcome(saved = 1))
        assertEquals(1, logs.size)

        operation.finish(DownloadOutcome(cancelled = true))
        assertEquals(2, logs.size)
        assertEquals(logs.first().properties["operation_id"], logs.last().properties["operation_id"])
        assertEquals("\"partial\"", logs.last().properties["result"].toString())
    }

    @Test
    fun unresolvedIsNotEmpty() {
        assertEquals("failed", DownloadOutcome(unresolved = true).result())
        assertEquals("empty", DownloadOutcome().result())
        assertEquals("cancelled", DownloadOutcome(cancelled = true).result())
        assertEquals("interrupted", DownloadOutcome(interrupted = true).result())
    }
}
