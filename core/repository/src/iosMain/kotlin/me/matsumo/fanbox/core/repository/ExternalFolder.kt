package me.matsumo.fanbox.core.repository

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSCocoaErrorDomain
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileReadNoSuchFileError
import platform.Foundation.NSFileWriteFileExistsError
import platform.Foundation.NSLog
import platform.Foundation.NSURL
import platform.Foundation.NSURLBookmarkCreationMinimalBookmark
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create
import kotlin.coroutines.resume

internal fun logFolderFailure(stage: String, reason: FolderError) {
    NSLog("DownloadSession: folder stage=$stage reason=$reason")
}

private fun logProviderError(stage: String, error: NSError?) {
    if (error == null) return

    // Kotlin の String は可変長引数で Objective-C のオブジェクトとして渡らないため、書式引数を使わない
    NSLog("DownloadSession: folder stage=$stage domain=${error.domain} code=${error.code}")
}

/** URL を文字列に変換せず、選択時または解決時に付与されたアクセス権を使う。 */
internal class ExternalFolder(
    val url: NSURL,
    override val isStale: Boolean = false,
) : FolderAccess {
    override fun start(): Boolean = url.startAccessingSecurityScopedResource()

    override fun stop() = url.stopAccessingSecurityScopedResource()

    @OptIn(BetaInteropApi::class)
    override fun bookmark(): String = memScoped {
        val failure = alloc<ObjCObjectVar<NSError?>>()
        val data = url.bookmarkDataWithOptions(
            options = NSURLBookmarkCreationMinimalBookmark,
            includingResourceValuesForKeys = null,
            relativeToURL = null,
            error = failure.ptr,
        )

        if (data == null) {
            logProviderError("bookmark", failure.value)
            throw FolderFailure(FolderError.Bookmark)
        }

        data.base64EncodedStringWithOptions(0u)
    }

    suspend fun copy(
        source: String,
        directory: String,
        name: String,
    ) {
        val result = suspendCancellableCoroutine<FolderError?> { continuation ->
            val coordinator = NSFileCoordinator(null)

            continuation.invokeOnCancellation { coordinator.cancel() }

            continuation.resume(
                value = coordinate(
                    coordinator = coordinator,
                    directory = directory,
                    source = source,
                    name = name,
                    isActive = { continuation.isActive },
                ),
            )
        }

        result?.let { throw FolderFailure(it) }
    }

    @OptIn(BetaInteropApi::class)
    private fun coordinate(
        coordinator: NSFileCoordinator,
        directory: String,
        source: String,
        name: String,
        isActive: () -> Boolean,
    ): FolderError? = memScoped {
        if (!isActive()) return FolderError.Coordination

        val failure = alloc<ObjCObjectVar<NSError?>>()
        var result: FolderError? = FolderError.Write

        coordinator.coordinateWritingItemAtURL(
            url = url,
            options = 0u,
            error = failure.ptr,
        ) { root ->
            if (root != null && isActive()) {
                result = copyFile(
                    root = root,
                    source = source,
                    directory = directory,
                    name = name,
                )
            }
        }

        logProviderError("coordinate", failure.value)

        if (failure.value != null) FolderError.Coordination else result
    }

    @OptIn(BetaInteropApi::class)
    private fun copyFile(
        root: NSURL,
        source: String,
        directory: String,
        name: String,
    ): FolderError? = memScoped {
        val manager = NSFileManager.defaultManager
        val parent = root.URLByAppendingPathComponent(directory) ?: return FolderError.Write
        val destination = parent.URLByAppendingPathComponent(name) ?: return FolderError.Write

        // 選択したルートが消えていても、その親にディレクトリを再作成しない。
        val exists = manager.fileExistsAtPath(parent.path.orEmpty())

        if (!exists) {
            val creationError = alloc<ObjCObjectVar<NSError?>>()
            val created = manager.createDirectoryAtURL(
                url = parent,
                withIntermediateDirectories = false,
                attributes = null,
                error = creationError.ptr,
            )

            if (!created) {
                logProviderError("mkdir", creationError.value)

                return FolderError.Write
            }
        }

        val failure = alloc<ObjCObjectVar<NSError?>>()
        val copied = manager.copyItemAtURL(
            srcURL = NSURL.fileURLWithPath(source),
            toURL = destination,
            error = failure.ptr,
        )

        if (copied) return null

        val error = failure.value
        logProviderError("copy", error)

        val isCollision = error?.domain == NSCocoaErrorDomain && error?.code == NSFileWriteFileExistsError

        if (isCollision) FolderError.Collision else FolderError.Write
    }
}

@OptIn(BetaInteropApi::class)
internal fun resolveFolder(bookmark: String): ExternalFolder = memScoped {
    val stale = alloc<BooleanVar>()
    val failure = alloc<ObjCObjectVar<NSError?>>()
    val data = NSData.create(
        base64EncodedString = bookmark,
        options = 0u,
    ) ?: throw FolderFailure(FolderError.Bookmark)
    val url = NSURL.URLByResolvingBookmarkData(
        bookmarkData = data,
        options = 0u,
        relativeToURL = null,
        bookmarkDataIsStale = stale.ptr,
        error = failure.ptr,
    ) ?: throw FolderFailure(resolveFailure(failure.value))

    ExternalFolder(url, stale.value)
}

private fun resolveFailure(error: NSError?): FolderError {
    logProviderError("resolve", error)

    val isMissing = error?.domain == NSCocoaErrorDomain && error?.code == NSFileReadNoSuchFileError

    return if (isMissing) FolderError.MissingRoot else FolderError.Bookmark
}
