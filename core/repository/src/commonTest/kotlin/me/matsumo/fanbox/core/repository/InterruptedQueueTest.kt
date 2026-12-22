package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import me.matsumo.fanbox.core.logs.category.PostsLog
import me.matsumo.fanbox.core.model.DownloadFileType
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostDetail.Body
import me.matsumo.fanbox.core.model.fanbox.PostDetail.FileItem
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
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

        assertEquals(0, queue.events.filterIsInstance<PostsLog.DownloadFinished>().size)
        queue.execution.resumed.complete(Unit)
        advanceTimeBy(1100.milliseconds)

        assertEquals(
            expected = listOf("first", "second"),
            actual = queue.saved,
        )
        assertEquals(3, queue.transfers)
        assertEquals(2, queue.events.filterIsInstance<PostsLog.DownloadRequested>().size)
        assertEquals(2, queue.events.filterIsInstance<PostsLog.DownloadFinished>().size)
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
        queue.execution.resumed.complete(Unit)
        advanceTimeBy(1100.milliseconds)

        assertEquals(
            expected = listOf("second"),
            actual = queue.saved,
        )
    }

    @Test
    fun keepsDataWhileWaitingForPermission() = runTest {
        verifyPause(false)
    }

    @Test
    fun keepsRemainingDataAfterFirstSave() = runTest {
        verifyPause(true)
    }

    private fun TestScope.verifyPause(isWholePost: Boolean) {
        val queue = Queue(backgroundScope, true)
        val count = if (isWholePost) 2 else 1

        queue.pauseForPermission(isWholePost)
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
    fun cancellationWhilePausedDiscardsData() = runTest {
        val queue = Queue(backgroundScope, true)

        queue.pauseForPermission(false)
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

    @Test
    fun drainsNewRequestsInBackgroundWithOneLease() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.onFirstSave = {
            queue.execution.isForeground = false
            queue.enqueueFile("third")
        }
        verifySession(queue)
    }

    private fun TestScope.verifySession(queue: Queue) {
        queue.shouldExpire = false
        queue.enqueue()
        advanceTimeBy(100.milliseconds)

        assertEquals(
            expected = listOf("first", "second", "third"),
            actual = queue.saved,
        )
        assertEquals(1, queue.execution.windows.size)
        assertEquals(
            expected = listOf(true),
            actual = queue.execution.results,
        )
    }

    @Test
    fun additionDuringLastSaveKeepsLease() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.onFirstSave = { queue.enqueueFile("added") }
        verifyAddition(queue)
    }

    private fun TestScope.verifyAddition(queue: Queue) {
        queue.shouldExpire = false
        queue.enqueueFile("only")
        advanceTimeBy(1.seconds)

        assertEquals(
            expected = listOf("only", "added"),
            actual = queue.saved,
        )
        assertEquals(1, queue.execution.ends)
    }

    @Test
    fun continuedStopDuringSaveNotifiesPartialOnce() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.onFirstSave = queue.execution::expire
        verifyPartial(queue)
    }

    private fun TestScope.verifyPartial(queue: Queue) {
        queue.shouldExpire = false
        queue.execution.isContinued = true
        queue.enqueue()
        advanceTimeBy(1.seconds)

        assertEquals(1, queue.execution.partial)
        assertEquals(0, queue.execution.interruptions)
        assertEquals(1, queue.transfers)

        queue.execution.resumed.complete(Unit)
        advanceTimeBy(1.seconds)

        assertEquals(2, queue.transfers)
        assertEquals(1, queue.execution.partial)
        assertEquals(
            expected = "second",
            actual = queue.saved.last(),
        )
    }

    @Test
    fun progressIncludesActiveRequestAndTracksPendingChanges() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.onFirstSave = { changeQueue(queue) }
        verifyProgress(queue)
    }

    private fun changeQueue(queue: Queue) {
        val progress = queue.execution.windows.single().progress

        assertEquals(2, progress.current.total)
        queue.enqueueFile("third")
        assertEquals(3, progress.current.total)
        queue.cancelNext()
        assertEquals(2, progress.current.total)
    }

    private fun TestScope.verifyProgress(queue: Queue) {
        queue.shouldExpire = false
        queue.enqueue()
        advanceTimeBy(1.seconds)

        val progress = queue.execution.windows.single().progress.current

        assertEquals(2, progress.total)
        assertEquals(2, progress.processed)
        assertEquals(
            expected = listOf("first", "third"),
            actual = queue.saved,
        )
    }

    @Test
    fun failureIsRetainedAfterNextSuccess() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.onFirstSave = { error("failed") }
        verifyFailure(queue)
    }

    private fun TestScope.verifyFailure(queue: Queue) {
        queue.shouldExpire = false
        queue.enqueue()
        advanceTimeBy(100.milliseconds)

        assertEquals(
            expected = listOf("second"),
            actual = queue.saved,
        )
        assertEquals(
            expected = listOf(false),
            actual = queue.execution.results,
        )
    }

    @Test
    fun stopWhileActiveDoesNotResubmitUntilActivation() = runTest {
        val queue = Queue(backgroundScope, false)

        queue.execution.isContinued = true
        verifyStop(queue)
    }

    private fun TestScope.verifyStop(queue: Queue) {
        val keys = queue.enqueue()

        advanceTimeBy(2.seconds)

        assertEquals(1, queue.execution.ends)
        assertEquals(1, queue.transfers)
        assertEquals(
            expected = keys.drop(1),
            actual = queue.keys(),
        )

        queue.execution.resumed.complete(Unit)
        advanceTimeBy(1.seconds)

        assertEquals(2, queue.execution.ends)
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
        var shouldExpire = true
        private val isFirstExpiry: Boolean get() = shouldExpire && transfers == 1
        var onFirstSave: () -> Unit = {}
        private var shouldPause = false
        private val postId = PostId("post")
        private lateinit var firstKey: String
        val events = mutableListOf<PostsLog>()
        private val repository = DownloadPostsRepositoryImpl(
            operations = DownloadOperations(events::add),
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

        fun cancelNext() = repository.cancelDownload(
            key = keys().first(),
        )

        fun cancelFirst() = repository.cancelDownload(firstKey)

        fun pauseForPermission(isWholePost: Boolean) {
            shouldPause = true

            if (isWholePost) {
                repository.requestDownloadPosts(
                    posts = listOf(post()),
                    isIgnoreFiles = false,
                )
            } else {
                enqueuePhoto()
                firstKey = keys().first()
            }
        }

        private fun enqueuePhoto() {
            val photo = ImageItem(
                id = PostItemId("image"),
                postId = postId,
                extension = "jpg",
                originalUrl = "photo",
                thumbnailUrl = "",
                aspectRatio = 1f,
            )

            repository.requestDownloadImages(
                postId = postId,
                title = "first",
                images = listOf(photo),
            )
        }

        fun keys() = repository.reservingPosts.value.map { it.key }

        fun enqueue(): List<String> {
            enqueueFile("first")
            enqueueFile("second")
            firstKey = keys().first()

            return keys()
        }

        fun enqueueFile(key: String) {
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

            if (isFirstExpiry && !isReceived) {
                execution.expire()

                if (shouldCancel) repository.cancelDownload(firstKey)

                currentCoroutineContext().ensureActive()
            }

            return item
        }

        override suspend fun shouldAwaitForeground(item: Item): Boolean {
            if (shouldPause) {
                val needsPrompt = item.type == Type.Image && item.originalUrl == "photo"
                val waits = needsPrompt && !execution.resumed.isCompleted

                if (waits) execution.isForeground = false

                return waits
            }

            if (isFirstExpiry && isReceived) execution.expire()

            return false
        }

        override suspend fun save(
            item: Item,
            requestType: RequestType,
            data: Item,
        ) {
            if (transfers == 1) onFirstSave()

            saved.add(item.originalUrl)
        }

        override fun discard(data: Item) {
            discards++
        }

        override suspend fun getSaveDirectory(requestType: RequestType) = "test"

        private fun detail(): PostDetail {
            val first = ImageItem(
                id = PostItemId("first"),
                postId = postId,
                extension = "jpg",
                originalUrl = "first",
                thumbnailUrl = "",
                aspectRatio = 1f,
            )
            val second = first.copy(
                id = PostItemId("second"),
                originalUrl = "photo",
            )

            return PostDetail(
                id = postId,
                title = "post",
                body = Body.Image(
                    text = "",
                    images = listOf(first, second),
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
