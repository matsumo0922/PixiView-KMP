package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import me.matsumo.fanbox.core.model.DownloadFileType
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail.FileItem
import me.matsumo.fanbox.core.model.fanbox.PostDetail.ImageItem
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.PostItemId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 実際の待機列にリクエストを追加し、通信と保存を置き換えて検証する。 */
class DownloadPostsRepositoryTest {
    private val postId = PostId("42")

    @Test
    fun missingDirectoryRequiresAndroidQForMediaStore() {
        assertFailsWith<IllegalStateException> { requireMediaStoreSupport(28) }
        requireMediaStoreSupport(29)
    }

    @Test
    fun failedSaveLogsFalseAndContinuesThroughNextRequest() = withQueue {
        failSave = true
        enqueueImagesAndFile()
        verifyResults(firstSuccess = false)
    }

    @Test
    fun failedReceiveLogsFalseWithoutSaving() = withQueue {
        failReceive = true
        enqueueImagesAndFile()
        verifyResults(firstSuccess = false)
    }

    @Test
    fun failedReportingDuringReceiveDoesNotStopOtherDownloads() = withQueue {
        failReceiveAndReporting()
        enqueueImagesAndFile()
        verifyResults(firstSuccess = false)
    }

    @Test
    fun cancelledSaveSkipsLogAndDiscardsRemainingDownloads() = withQueue {
        cancelSave = true
        enqueueImages()
        verifyCancellation()
    }

    @Test
    fun failedLogDoesNotStopSavesOrNextRequest() = withQueue {
        failLog = true
        enqueueImagesAndFile()
        verifyResults(firstSuccess = true)
    }

    @Test
    fun failedPostDetailDoesNotStopNextRequest() = withQueue {
        enqueueFailingPost()
        enqueueImages()
        verifyRecovery()
    }

    @Test
    fun imagesUseZeroBasedNumbersAndFilesUseIds() = withQueue {
        enqueueImages()
        enqueueFile()
        verifyNames()
    }

    @Test
    fun originalSettingDownloadsOriginalsForAllImages() = withQueue {
        enqueueImages()
        verifyUrls(
            expected = listOf("a", "b", "c"),
        )
    }

    @Test
    fun onlyGifThumbnailsUseThumbnailUrl() = withQueue(fileType = DownloadFileType.THUMBNAIL) {
        enqueueImages()
        verifyUrls(
            expected = listOf("thumb-a", "b", "thumb-c"),
        )
    }

    @Test
    fun limitsTransfersToTwo() = withQueue {
        enqueueImages()
        verifyParallelism(2)
    }

    @Test
    fun allowsAllTransfersWithoutLimit() = withQueue(parallelism = null) {
        enqueueImages()
        verifyParallelism(3)
    }

    @Test
    fun keepsServiceThroughLastTransferAndRequestsAddedDuringDownload() = withQueue {
        enqueueImagesAndFile()
        addDuringLastTransfer()
        verifyServiceEnded(5)
    }

    @Test
    fun rejectedServiceStillSavesAndFinishes() = withQueue {
        rejectStart = true
        enqueueFile()
        verifyServiceEnded(1)
    }

    @Test
    fun cancellingAllPendingRequestsEndsServiceAfterActiveTransfer() = withQueue {
        enqueueImagesAndFile()
        clearPendingDuringTransfer()
        verifyServiceEnded(3)
    }

    @Test
    fun cancellingBeforeFirstClaimStillRequestsStop() = withQueue {
        clearOnStart = true
        enqueueImagesAndFile()
        verifyServiceEnded(0)
    }

    private fun withQueue(
        parallelism: Int? = 2,
        fileType: DownloadFileType = DownloadFileType.ORIGINAL,
        block: suspend QueueFixture.() -> Unit,
    ) = runBlocking {
        withTimeout(10.seconds) {
            try {
                QueueFixture(
                    scope = this,
                    parallelism = parallelism,
                    fileType = fileType,
                ).block()
            } finally {
                coroutineContext.cancelChildren()
            }
        }
    }

    /** 単一スレッド上で転送を一度中断し、同時に進行する件数と保存順を観測する。 */
    private inner class QueueFixture(
        scope: CoroutineScope,
        parallelism: Int?,
        fileType: DownloadFileType,
    ) : DownloadStorage<Item>,
        DownloadService {
        private val stopped = CompletableDeferred<Unit>()
        private val hold = CompletableDeferred<Unit>()
        private var pauseAtSave = 0
        private var starts = 0
        private var stops = 0
        var rejectStart = false
        var clearOnStart = false

        private val failure = IllegalStateException("detail")
        private val failures = mutableListOf<Throwable>()
        private val urls = mutableListOf<String>()
        private val saved = MutableStateFlow(emptyList<Item>())
        private val events = MutableStateFlow(emptyList<Pair<String, Boolean>>())
        private val discarded = MutableStateFlow(emptyList<Item>())
        var cancelSave = false
        var failReceive = false
        var failSave = false
        var failLog = false
        private var failReport = false
        private var active = 0
        private var peak = 0

        private val repository = DownloadPostsRepositoryImpl(
            storage = this,
            getPostDetail = { throw failure },
            download = { url, _, write ->
                urls.add(url)
                simulateTransfer(write)
            },
            fileType = { fileType },
            scope = scope,
            parallelism = parallelism,
            execution = AndroidDownloadExecution(this),
            reportFailure = ::recordFailure,
            logDownload = ::recordDownload,
        )

        override fun start() {
            starts++

            check(!rejectStart) { "Service start denied" }

            if (clearOnStart) {
                repository.reservingPosts.value.forEach { repository.cancelDownload(it.key) }
            }
        }

        override fun stop() {
            stops++
            stopped.complete(Unit)
        }

        suspend fun addDuringLastTransfer() {
            pauseAtSave = 4
            saved.first { it.size == pauseAtSave }

            assertEquals(0, repository.reservingPosts.value.size)
            assertEquals(1, starts)
            assertEquals(0, stops)

            enqueueFile()
            hold.complete(Unit)
        }

        suspend fun clearPendingDuringTransfer() {
            pauseAtSave = 1
            saved.first { it.size == pauseAtSave }

            val pending = repository.reservingPosts.value.single()

            repository.cancelDownload(pending.key)

            assertEquals(0, stops)

            hold.complete(Unit)
        }

        suspend fun verifyServiceEnded(expectedSaved: Int) {
            stopped.await()

            assertEquals(expectedSaved, saved.value.size)
            assertEquals(1, starts)
            assertEquals(1, stops)
        }

        private suspend fun simulateTransfer(write: suspend (ByteArray) -> Unit) {
            active++
            peak = maxOf(peak, active)

            yield()
            write(byteArrayOf(1))

            active--
        }

        override suspend fun receive(item: Item, transfer: ChunkTransfer): Item {
            check(!failReceive || item.name != "image-000-42-a") { "receive" }
            transfer { }

            return item
        }

        override suspend fun save(
            item: Item,
            requestType: RequestType,
            data: Item,
        ) {
            saved.value += item

            if (saved.value.size == pauseAtSave) hold.await()

            if (cancelSave) throw CancellationException("cancelled")

            check(!failSave || item.name != "image-000-42-a") { "save" }
        }

        override fun discard(data: Item) {
            discarded.value += data
        }

        suspend fun verifyCancellation() {
            val remaining = discarded.first { it.size >= 2 }

            assertEquals(
                expected = listOf("image-001-42-b", "image-002-42-c"),
                actual = remaining.map { it.name },
            )
            assertEquals(
                expected = emptyList(),
                actual = events.value,
            )
        }

        override suspend fun getSaveDirectory(requestType: RequestType): String = "test"

        fun failReceiveAndReporting() {
            failReceive = true
            failLog = true
            failReport = true
        }

        private fun recordFailure(exception: Throwable) {
            failures.add(exception)
            check(!failReport) { "report" }
        }

        private fun recordDownload(item: Item, success: Boolean) {
            events.value += item.name to success
            check(!failLog || item.name != "image-000-42-a") { "log" }
        }

        fun enqueueImagesAndFile() {
            enqueueImages()
            enqueueFile()
        }

        suspend fun verifyResults(firstSuccess: Boolean) {
            val results = events.first { it.size >= 4 }
            val names = listOf("image-000-42-a", "image-001-42-b", "image-002-42-c", "file-42-d")

            assertEquals(
                expected = names.zip(listOf(firstSuccess, true, true, true)),
                actual = results,
            )
            assertEquals(
                expected = if (failReceive) names.drop(1) else names,
                actual = saved.value.map { it.name },
            )
            assertEquals(
                expected = if (failReceive) listOf("receive") else emptyList(),
                actual = failures.map { it.message },
            )
        }

        suspend fun enqueueFailingPost() {
            repository.requestDownloadPosts(
                posts = listOf(post()),
                isIgnoreFiles = false,
            )

            repository.reservingPosts.first { it.isNotEmpty() }
        }

        fun enqueueImages() {
            repository.requestDownloadImages(
                postId = postId,
                title = "images",
                images = listOf(
                    image(
                        id = "a",
                        extension = "GIF",
                    ),
                    image(
                        id = "b",
                        extension = "jpg",
                    ),
                    image(
                        id = "c",
                        extension = "gif",
                    ),
                ),
            )
        }

        fun enqueueFile() {
            val file = FileItem(
                id = PostItemId("d"),
                postId = postId,
                name = "source",
                extension = "zip",
                size = 1,
                url = "file",
            )

            repository.requestDownloadFiles(
                postId = postId,
                title = "files",
                files = listOf(file),
            )
        }

        suspend fun verifyRecovery() {
            saved.first { it.size == 3 }

            val observed = assertIs<IllegalStateException>(
                value = failures.single(),
            )

            assertEquals(
                expected = failure.message,
                actual = observed.message,
            )
        }

        suspend fun verifyNames() {
            val items = saved.first { it.size == 4 }

            assertEquals(
                expected = listOf("image-000-42-a", "image-001-42-b", "image-002-42-c", "file-42-d"),
                actual = items.map { it.name },
            )
        }

        suspend fun verifyUrls(expected: List<String>) {
            saved.first { it.size == 3 }

            assertEquals(
                expected = expected.sorted(),
                actual = urls.sorted(),
            )
        }

        suspend fun verifyParallelism(expected: Int) {
            saved.first { it.size == 3 }

            assertEquals(expected, peak)
        }
    }

    private fun image(id: String, extension: String) = ImageItem(
        id = PostItemId(id),
        postId = postId,
        extension = extension,
        originalUrl = id,
        thumbnailUrl = "thumb-$id",
        aspectRatio = 1f,
    )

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
