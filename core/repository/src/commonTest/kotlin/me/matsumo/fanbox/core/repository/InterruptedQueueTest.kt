package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import me.matsumo.fanbox.core.model.DownloadFileType
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import me.matsumo.fanbox.core.model.fanbox.PostDetail.FileItem
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.PostItemId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

/** 実際の監視ループに二件を渡し、前面復帰後の順番と回収を検証する。 */
@OptIn(ExperimentalCoroutinesApi::class)
class InterruptedQueueTest {
    @Test
    fun expiryDuringTransferRetriesOnlyCurrentRequest() = runTest {
        verifyRetry(false)
    }

    @Test
    fun expiryBeforeSaveDiscardsReceivedFile() = runTest {
        verifyRetry(true)
    }

    private fun TestScope.verifyRetry(isReceived: Boolean) {
        val queue = Queue(backgroundScope, isReceived)
        val keys = queue.enqueue()

        advanceTimeBy(1600.milliseconds)

        assertEquals(
            expected = keys,
            actual = queue.keys(),
        )
        assertEquals(
            expected = if (isReceived) 1 else 0,
            actual = queue.discards,
        )

        queue.execution.isForeground = true
        advanceTimeBy(1100.milliseconds)

        assertEquals(
            expected = listOf("first", "second"),
            actual = queue.saved,
        )
        assertEquals(3, queue.transfers)
    }

    @Test
    fun cancellationDuringExpiryDoesNotRestoreRequest() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.shouldCancel = true
        verifyCancellation(queue)
    }

    private fun TestScope.verifyCancellation(queue: Queue) {
        queue.enqueue()
        advanceTimeBy(900.milliseconds)
        queue.execution.isForeground = true
        advanceTimeBy(1100.milliseconds)

        assertEquals(
            expected = listOf("second"),
            actual = queue.saved,
        )
    }

    /** 最初のリクエストの受信中または保存直前にだけ期限切れを発生させる。 */
    private class Queue(scope: CoroutineScope, private val isReceived: Boolean) : DownloadStorage<Item> {
        val execution = FakeExecution()
        val saved = mutableListOf<String>()
        var discards = 0
        var transfers = 0
        var shouldCancel = false
        private lateinit var firstKey: String
        private val repository = DownloadPostsRepositoryImpl(
            storage = this,
            getPostDetail = { error("unexpected post") },
            download = { _, _, _ -> error("unexpected network") },
            fileType = { DownloadFileType.ORIGINAL },
            scope = scope,
            parallelism = 2,
            execution = execution,
            reportFailure = { error("unexpected failure") },
            logDownload = { _, _ -> },
        )

        fun keys() = repository.reservingPosts.value.map { it.key }

        fun enqueue(): List<String> {
            enqueueFile("first")
            enqueueFile("second")
            firstKey = keys().first()

            return keys()
        }

        private fun enqueueFile(key: String) {
            val postId = PostId("post")
            val item = FileItem(
                id = PostItemId(key),
                postId = postId,
                name = key,
                extension = "zip",
                size = 1,
                url = key,
            )

            repository.requestDownloadFiles(
                postId = postId,
                title = key,
                files = listOf(item),
            )
        }

        override suspend fun receive(item: Item, transfer: ChunkTransfer): Item {
            transfers++

            if (transfers == 1 && !isReceived) {
                execution.expire()

                if (shouldCancel) repository.cancelDownload(firstKey)

                currentCoroutineContext().ensureActive()
            }

            return item
        }

        override suspend fun awaitSave(item: Item) {
            if (transfers == 1 && isReceived) execution.expire()
        }

        override suspend fun save(
            item: Item,
            requestType: RequestType,
            data: Item,
        ) {
            saved.add(item.originalUrl)
        }

        override fun discard(data: Item) {
            discards++
        }

        override suspend fun getSaveDirectory(requestType: RequestType) = "test"
    }
}
