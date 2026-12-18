package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import platform.posix.AT_FDCWD
import platform.posix.EEXIST
import platform.posix.EINTR
import platform.posix.ENOENT
import platform.posix.O_CREAT
import platform.posix.O_DIRECTORY
import platform.posix.O_EXCL
import platform.posix.O_NOFOLLOW
import platform.posix.O_RDONLY
import platform.posix.O_WRONLY
import platform.posix.RENAME_EXCL
import platform.posix.S_IRUSR
import platform.posix.S_IRWXU
import platform.posix.S_IWUSR
import platform.posix.close
import platform.posix.errno
import platform.posix.mkdirat
import platform.posix.open
import platform.posix.openat
import platform.posix.renameatx_np
import platform.posix.unlink
import platform.posix.write

internal suspend fun writeDownload(path: String, transfer: ChunkTransfer) {
    val descriptor = open(path, O_WRONLY or O_CREAT or O_EXCL, S_IRUSR or S_IWUSR)
    check(descriptor >= 0) { "open failed: errno=$errno" }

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
        if (completed) check(closed) { "close failed: errno=$closeError" }
    }
}

private fun writeChunk(descriptor: Int, chunk: ByteArray) {
    var offset = 0
    while (offset < chunk.size) {
        val written = chunk.usePinned {
            write(
                __fd = descriptor,
                __buf = it.addressOf(offset),
                __nbyte = (chunk.size - offset).toULong(),
            )
        }

        if (written < 0 && errno == EINTR) continue
        check(written > 0) { "write failed: errno=$errno" }

        offset += written.toInt()
    }
}

/** 保存先の各階層をシンボリックリンクを辿らずに開き、同名ファイルを上書きせず移動する。 */
internal fun moveDownload(
    path: String,
    documents: String,
    directory: String,
    fileName: String,
) {
    val root = open(documents, O_RDONLY or O_DIRECTORY or O_NOFOLLOW)
    check(root >= 0) { "open Documents failed: errno=$errno" }

    try {
        withDirectory(root, "FANBOX") { fanbox ->
            withDirectory(fanbox, directory) { destination ->
                val result = renameatx_np(AT_FDCWD, path, destination, fileName, RENAME_EXCL.toUInt())

                check(result == 0) { "move failed: errno=$errno" }
            }
        }
    } finally {
        close(root)
    }
}

private fun withDirectory(
    parent: Int,
    name: String,
    block: (Int) -> Unit,
) {
    val created = mkdirat(parent, name, S_IRWXU.toUShort()) == 0
    check(created || errno == EEXIST) { "mkdirat failed: errno=$errno" }

    val directory = openat(parent, name, O_RDONLY or O_DIRECTORY or O_NOFOLLOW)
    check(directory >= 0) { "openat failed: errno=$errno" }

    try {
        block(directory)
    } finally {
        close(directory)
    }
}

internal fun removeDownload(path: String) {
    if (unlink(path) != 0 && errno != ENOENT) {
        val code = errno
        Napier.e { "Failed to remove temporary download: errno=$code" }
    }
}
