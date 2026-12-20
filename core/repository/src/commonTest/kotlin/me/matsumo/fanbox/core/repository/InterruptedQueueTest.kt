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
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body
import me.matsumo.fanbox.core.model.fanbox.PostDetail.FileItem
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.PostItemId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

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

    @Test
    fun continuedStopNotifiesOnceWithoutRetry() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.execution.isContinued = true
        verifyInterruption(queue)
    }

    private fun TestScope.verifyInterruption(queue: Queue) {
        verifyCancellation(queue)

        assertEquals(1, queue.execution.interruptions)
        assertEquals(0, queue.execution.partial)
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

    @Test
    fun keepsAttachmentWhileSuspended() = runTest {
        verifyPause(false)
    }

    @Test
    fun keepsPostAttachmentAfterSavingPhoto() = runTest {
        verifyPause(true)
    }

    private fun TestScope.verifyPause(isWholePost: Boolean) {
        val queue = Queue(backgroundScope, true)
        val count = if (isWholePost) 2 else 1

        queue.pauseOnFile(isWholePost)
        advanceTimeBy(60.seconds)

        assertEquals(1, queue.execution.ends)
        assertEquals(0, queue.discards)
        assertEquals(count - 1, queue.saved.size)

        queue.execution.resumed.complete(Unit)
        advanceTimeBy(1.seconds)

        assertEquals(2, queue.execution.ends)
        assertEquals(count, queue.transfers)
        assertEquals(count, queue.saved.size)
        assertEquals(0, queue.execution.partial)
    }

    @Test
    fun cancellationWhilePausedDiscardsAttachment() = runTest {
        val queue = Queue(backgroundScope, true)

        queue.pauseOnFile(false)
        verifyDiscard(queue)
    }

    private fun TestScope.verifyDiscard(queue: Queue) {
        advanceTimeBy(1.seconds)
        queue.cancelFirst()
        advanceTimeBy(1.seconds)

        assertEquals(1, queue.execution.ends)
        assertEquals(1, queue.discards)
        assertEquals(0, queue.saved.size)
    }

    /** 最初のリクエストの受信中または保存直前にだけ期限切れを発生させる。 */
    private class Queue(scope: CoroutineScope, private val isReceived: Boolean) : DownloadStorage<Item> {
        val execution = FakeExecution()
        val saved = mutableListOf<String>()
        var discards = 0
        var transfers = 0
        var shouldCancel = false
        private var shouldPause = false
        private val postId = PostId("post")
        private lateinit var firstKey: String
        private val repository = DownloadPostsRepositoryImpl(
            storage = this,
            getPostDetail = { detail() },
            download = { _, _, _ -> error("unexpected network") },
            fileType = { DownloadFileType.ORIGINAL },
            scope = scope,
            parallelism = 2,
            execution = execution,
            reportFailure = { error("unexpected failure") },
            logDownload = { _, _ -> },
        )

        fun cancelFirst() = repository.cancelDownload(firstKey)

        fun pauseOnFile(isWholePost: Boolean) {
            shouldPause = true

            if (isWholePost) {
                repository.requestDownloadPost(
                    post = post(),
                    isIgnoreFiles = false,
                )
            } else {
                enqueueFile("first")
                firstKey = keys().first()
            }
        }

        fun keys() = repository.reservingPosts.value.map { it.key }

        fun enqueue(): List<String> {
            enqueueFile("first")
            enqueueFile("second")
            firstKey = keys().first()

            return keys()
        }

        private fun enqueueFile(key: String) {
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

        override suspend fun shouldAwaitForeground(item: Item): Boolean {
            if (shouldPause) {
                execution.isForeground = false

                return item.type == Type.File
            }

            if (transfers == 1 && isReceived) execution.expire()

            return false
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

        private fun detail(): PostDetail {
            val file = FileItem(
                id = PostItemId("attachment"),
                postId = postId,
                name = "photo",
                extension = "jpg",
                size = 1,
                url = "photo",
            )

            return PostDetail(
                id = postId,
                title = "post",
                body = Body.File(
                    text = "",
                    files = listOf(file),
                ),
                coverImageUrl = null,
                commentCount = 0,
                excerpt = "",
                feeRequired = 0,
                hasAdultContent = false,
                imageForShare = "",
                isLiked = false,
                isRestricted = false,
                likeCount = 0,
                tags = emptyList(),
                updatedDatetime = Instant.fromEpochMilliseconds(0),
                publishedDatetime = Instant.fromEpochMilliseconds(0),
                nextPost = null,
                prevPost = null,
                user = null,
            )
        }

        private fun post() = Post(
            id = postId,
            title = "post",
            cover = null,
            user = null,
            excerpt = "",
            feeRequired = 0,
            hasAdultContent = false,
            isLiked = false,
            isRestricted = false,
            likeCount = 0,
            commentCount = 0,
            tags = emptyList(),
            publishedDatetime = Instant.fromEpochMilliseconds(0),
            updatedDatetime = Instant.fromEpochMilliseconds(0),
        )
    }
}
