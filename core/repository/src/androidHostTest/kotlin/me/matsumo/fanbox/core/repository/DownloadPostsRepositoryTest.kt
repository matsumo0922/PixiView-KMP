package me.matsumo.fanbox.core.repository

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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 実際の待機列にリクエストを追加し、通信と保存を置き換えて検証する。 */
class DownloadPostsRepositoryTest {
    private val postId = PostId("42")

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
    ) : DownloadStorage<Unit> {
        private val failure = IllegalStateException("detail")
        private val failures = mutableListOf<Throwable>()
        private val urls = mutableListOf<String>()
        private val saved = MutableStateFlow(emptyList<Item>())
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
            reportFailure = { failures.add(it) },
            logTransfer = { _, _ -> },
        )

        private suspend fun simulateTransfer(write: suspend (ByteArray) -> Unit) {
            active++
            peak = maxOf(peak, active)

            yield()
            write(byteArrayOf(1))

            active--
        }

        override suspend fun receive(item: Item, transfer: ChunkTransfer) {
            transfer { }
        }

        override suspend fun save(
            item: Item,
            requestType: RequestType,
            data: Unit,
        ) {
            saved.value += item
        }

        override suspend fun getSaveDirectory(requestType: RequestType): String = "test"

        suspend fun enqueueFailingPost() {
            repository.requestDownloadPost(
                post = post(),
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
