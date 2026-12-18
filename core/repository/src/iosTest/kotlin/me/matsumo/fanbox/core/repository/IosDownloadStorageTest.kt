package me.matsumo.fanbox.core.repository

import kotlinx.cinterop.readBytes
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.PostItemId
import me.matsumo.fanbox.core.model.fanbox.User
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.posix.symlink
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

/** テストごとに隔離したディレクトリで、受信から保存・破棄までを検証する。 */
class IosDownloadStorageTest {
    private val manager = NSFileManager.defaultManager
    private val root = "${NSTemporaryDirectory()}/${Uuid.random()}"
    private val documents = "$root/Documents"
    private val temporary = "$root/tmp"
    private val storage = IosDownloadStorage(
        documents = documents,
        temporaryDirectory = temporary,
    )
    private val file = Item(
        postId = PostId("42"),
        itemId = PostItemId("abc"),
        name = "file-42-abc",
        extension = "zip",
        originalUrl = "",
        thumbnailUrl = "",
        type = Type.File,
    )

    private val image = file.copy(
        extension = "gif",
        type = Type.Image,
    )

    @BeforeTest
    fun prepare() {
        createDirectory(documents)
        createDirectory(temporary)
    }

    @AfterTest
    fun clean() {
        assertTrue(
            actual = manager.removeItemAtPath(root, null),
        )
    }

    @Test
    fun chunksAreAppendedAndMovedToDocuments() = runBlocking {
        val download = storage.receive(file, ::writeChunks)

        storage.save(
            item = file,
            requestType = RequestType.File,
            data = download,
        )
        verifySavedFile()
    }

    @Test
    fun invalidCreatorNamesUseFallback() {
        for (name in listOf(null, "", "  ", ".", "..", "/", "../..")) {
            assertEquals(
                expected = "UnknownUser",
                actual = creatorDirectory(name),
            )
        }
    }

    @Test
    fun wholePostStaysUnderFanbox() = runBlocking {
        val type = RequestType.WholePost(
            post = post("../../artist/作品"),
            isIgnoreFiles = false,
        )

        saveFile(
            download = receiveFile(),
            type = type,
        )
        assertBytes("$documents/FANBOX/artist_作品/file-42-abc.zip")
    }

    @Test
    fun symlinkDoesNotRedirectWrites() = runBlocking {
        redirectFilesDirectory()

        saveFile(
            download = receiveFile(),
        )
        verifyRedirectBlocked()
    }

    private fun redirectFilesDirectory() {
        createDirectory("$documents/FANBOX")
        assertEquals(
            expected = 0,
            actual = symlink(root, "$documents/FANBOX/files"),
        )
    }

    private fun verifyRedirectBlocked() {
        assertFalse(
            actual = manager.fileExistsAtPath("$root/file-42-abc.zip"),
        )
        assertTemporaryEmpty()
    }

    @Test
    fun repeatedDownloadsAreIndependentAndKeepExistingFile() = runBlocking {
        saveTwice()
        verifySavedFile()
    }

    private suspend fun saveTwice() {
        val first = receiveFile()
        val second = storage.receive(file) { write -> write(byteArrayOf(9)) }

        assertTrue(first.path != second.path)
        assertBytes(first.path)
        saveFile(first)
        saveFile(second)
    }

    private fun verifySavedFile() {
        assertBytes("$documents/FANBOX/files/file-42-abc.zip")
        assertTemporaryEmpty()
    }

    @Test
    fun failedTransferRemovesPartialFile() = runBlocking {
        assertFailsWith<IllegalStateException> {
            storage.receive(file) { write ->
                write(byteArrayOf(1))
                error("Transfer failed")
            }
        }

        assertTemporaryEmpty()
    }

    @Test
    fun cancelledTransferRemovesPartialFile() = runBlocking {
        val transfer = launch(start = CoroutineStart.UNDISPATCHED) {
            storage.receive(file) { write ->
                write(byteArrayOf(1))
                awaitCancellation()
            }
        }

        transfer.cancelAndJoin()
        assertTemporaryEmpty()
    }

    @Test
    fun requestEndingBeforeSaveRemovesCompletedTransfer() = runBlocking {
        coroutineScope {
            async { receiveFile() }.await()
        }

        assertTemporaryEmpty()
    }

    @Test
    fun imageDataIsAvailableUntilPhotoSaveReturns() = runBlocking {
        verifyPhotoResource()
        assertTemporaryEmpty()
    }

    private suspend fun verifyPhotoResource() {
        val saved = mutableListOf<String>()
        val photos = photoStorage(saved)
        val download = photos.receive(image, ::writeChunks)

        photos.save(
            item = image,
            requestType = RequestType.Image,
            data = download,
        )

        assertEquals(
            expected = download.path,
            actual = saved.single(),
        )
    }

    @Test
    fun failedImageSaveCleansUpAndAllowsNextFile() = runBlocking {
        val photos = IosDownloadStorage(
            documents = documents,
            temporaryDirectory = temporary,
            savePhoto = { error("Denied") },
        )

        saveImageThenFile(photos)
        verifySavedFile()
    }

    @Test
    fun photoCancellationPropagatesAndRemovesTemporaryFile() = runBlocking {
        val photos = IosDownloadStorage(
            documents = documents,
            temporaryDirectory = temporary,
            savePhoto = { throw CancellationException("Cancelled") },
        )

        assertFailsWith<CancellationException> { saveImage(photos) }
        assertTemporaryEmpty()
    }

    private suspend fun saveImage(photos: IosDownloadStorage) {
        photos.save(
            item = image,
            requestType = RequestType.Image,
            data = photos.receive(image, ::writeChunks),
        )
    }

    private suspend fun saveImageThenFile(photos: IosDownloadStorage) {
        saveImage(photos)
        photos.save(
            item = file,
            requestType = RequestType.File,
            data = photos.receive(file, ::writeChunks),
        )
    }

    private fun photoStorage(saved: MutableList<String>) = IosDownloadStorage(
        documents = documents,
        temporaryDirectory = temporary,
        savePhoto = { path ->
            assertTrue(
                actual = path.endsWith(".gif"),
            )
            assertBytes(path)
            saved.add(path)
        },
    )

    private fun createDirectory(path: String) {
        assertTrue(
            actual = manager.createDirectoryAtPath(
                path = path,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            ),
        )
    }

    private suspend fun receiveFile(): TemporaryDownload = storage.receive(file, ::writeChunks)

    private suspend fun writeChunks(write: suspend (ByteArray) -> Unit) {
        write(byteArrayOf(1, 0))
        write(byteArrayOf())
        write(byteArrayOf(-1, 3))
    }

    private suspend fun saveFile(
        download: TemporaryDownload,
        type: RequestType = RequestType.File,
    ) {
        storage.save(
            item = file,
            requestType = type,
            data = download,
        )
    }

    private fun assertBytes(path: String) {
        val data = checkNotNull(manager.contentsAtPath(path)) { "Missing file: $path" }

        assertContentEquals(
            expected = byteArrayOf(1, 0, -1, 3),
            actual = data.bytes?.readBytes(data.length.toInt()),
        )
    }

    private fun assertTemporaryEmpty() {
        assertEquals(
            expected = emptyList<String>(),
            actual = manager.contentsOfDirectoryAtPath(temporary, null),
        )
    }

    private fun post(name: String) = Post(
        id = file.postId,
        title = "post",
        cover = null,
        user = User(
            userId = null,
            creatorId = null,
            name = name,
            iconUrl = null,
        ),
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
