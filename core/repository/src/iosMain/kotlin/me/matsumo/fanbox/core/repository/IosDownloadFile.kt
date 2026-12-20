package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import platform.Foundation.NSCocoaErrorDomain
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileWriteFileExistsError
import platform.posix.EINTR
import platform.posix.ENOENT
import platform.posix.O_CREAT
import platform.posix.O_EXCL
import platform.posix.O_WRONLY
import platform.posix.S_IRUSR
import platform.posix.S_IWUSR
import platform.posix.close
import platform.posix.errno
import platform.posix.open
import platform.posix.unlink
import platform.posix.write

internal suspend fun writeDownload(path: String, transfer: ChunkTransfer) {
    val descriptor = open(path, O_WRONLY or O_CREAT or O_EXCL, S_IRUSR or S_IWUSR)
    if (descriptor < 0) error("open failed: errno=$errno")

    var completed = false
    try {
        transfer { chunk ->
            currentCoroutineContext().ensureActive()
            writeChunk(descriptor, chunk)
        }

        currentCoroutineContext().ensureActive()
        completed = true
    } finally {
        val closed = close(descriptor) == 0
        val closeError = errno

        if (!completed || !closed) removeDownload(path)
        if (completed && !closed) error("close failed: errno=$closeError")
    }
}

private fun writeChunk(descriptor: Int, chunk: ByteArray) {
    var offset = 0
    while (offset < chunk.size) {
        val written = chunk.usePinned {
            write(descriptor, it.addressOf(offset), (chunk.size - offset).toULong())
        }

        if (written < 0 && errno == EINTR) continue
        if (written <= 0) error("write failed: errno=$errno")

        offset += written.toInt()
    }
}

internal fun moveDownload(
    path: String,
    documents: String,
    directory: String,
    fileName: String,
) {
    val manager = NSFileManager.defaultManager
    val destination = "$documents/FANBOX/$directory"

    fileOperation("create directory") { failure ->
        manager.createDirectoryAtPath(
            path = destination,
            withIntermediateDirectories = true,
            attributes = null,
            error = failure,
        )
    }

    // 同名のファイルは保存済みとして扱い、上書きも失敗にもしない。
    fileOperation("move file", NSError?::isExistingFile) { failure ->
        manager.moveItemAtPath(
            srcPath = path,
            toPath = "$destination/$fileName",
            error = failure,
        )
    }
}

internal fun NSError?.isExistingFile(): Boolean = this?.domain == NSCocoaErrorDomain && this?.code == NSFileWriteFileExistsError

@OptIn(BetaInteropApi::class)
private fun fileOperation(
    name: String,
    isAccepted: (NSError?) -> Boolean = { false },
    operation: (CPointer<ObjCObjectVar<NSError?>>) -> Boolean,
) {
    memScoped {
        val failure = alloc<ObjCObjectVar<NSError?>>()
        failure.value = null

        val isCompleted = operation(failure.ptr) || isAccepted(failure.value)

        if (!isCompleted) error("Failed to $name: ${failure.value?.localizedDescription}")
    }
}

internal fun removeDownload(path: String) {
    if (unlink(path) != 0 && errno != ENOENT) {
        val code = errno
        Napier.e { "Failed to remove temporary download: errno=$code" }
    }
}
