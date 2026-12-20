package me.matsumo.fanbox.core.repository

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.Foundation.NSCocoaErrorDomain
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileReadNoSuchFileError
import platform.Foundation.NSFileWriteFileExistsError
import platform.Foundation.NSURL
import platform.Foundation.NSURLBookmarkCreationMinimalBookmark
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create

/** URL を文字列に変換せず、選択時または解決時に付与されたアクセス権を使う。 */
internal class ExternalFolder(
    val url: NSURL,
    override val isStale: Boolean = false,
) : FolderAccess {
    override fun start(): Boolean = url.startAccessingSecurityScopedResource()

    override fun stop() = url.stopAccessingSecurityScopedResource()

    override fun bookmark(): String {
        val data = url.bookmarkDataWithOptions(
            options = NSURLBookmarkCreationMinimalBookmark,
            includingResourceValuesForKeys = null,
            relativeToURL = null,
            error = null,
        ) ?: throw FolderFailure(FolderError.Bookmark)

        return data.base64EncodedStringWithOptions(0u)
    }

    @OptIn(BetaInteropApi::class)
    fun copy(
        source: String,
        directory: String,
        name: String,
    ) = memScoped {
        val failure = alloc<ObjCObjectVar<NSError?>>()
        var result: FolderError? = FolderError.Write

        NSFileCoordinator(null).coordinateWritingItemAtURL(
            url = url,
            options = 0u,
            error = failure.ptr,
        ) { root ->
            if (root != null) {
                result = copyFile(
                    root = root,
                    source = source,
                    directory = directory,
                    name = name,
                )
            }
        }

        if (failure.value != null) throw FolderFailure(FolderError.Coordination)
        result?.let { throw FolderFailure(it) }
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
            val created = manager.createDirectoryAtURL(
                url = parent,
                withIntermediateDirectories = false,
                attributes = null,
                error = null,
            )

            if (!created) return FolderError.Write
        }

        val failure = alloc<ObjCObjectVar<NSError?>>()
        val copied = manager.copyItemAtURL(
            srcURL = NSURL.fileURLWithPath(source),
            toURL = destination,
            error = failure.ptr,
        )

        if (copied) return null

        val error = failure.value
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
    val isMissing = error?.domain == NSCocoaErrorDomain && error?.code == NSFileReadNoSuchFileError

    return if (isMissing) FolderError.MissingRoot else FolderError.Bookmark
}
