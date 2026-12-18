package me.matsumo.fanbox.core.repository

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import platform.Foundation.NSData
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.closeFile
import platform.Foundation.create
import platform.Foundation.fileHandleForWritingAtPath
import platform.Foundation.writeData
import platform.UIKit.UIImage
import platform.UIKit.UIImageWriteToSavedPhotosAlbum

/** 受信したチャンクをメモリで結合し、写真ライブラリまたは Documents に保存する。 */
@OptIn(ExperimentalForeignApi::class)
internal class IosDownloadStorage : DownloadStorage<ByteArray> {
    override suspend fun getSaveDirectory(requestType: RequestType): String = "Unknown"

    override suspend fun receive(item: Item, transfer: ChunkTransfer): ByteArray {
        val buffer = mutableListOf<ByteArray>()

        transfer { chunk -> buffer += chunk }

        val bytes = ByteArray(
            size = buffer.sumOf { it.size },
        )
        var offset = 0

        for (chunk in buffer) {
            chunk.copyInto(bytes, offset)
            offset += chunk.size
        }

        return bytes
    }

    override suspend fun save(
        item: Item,
        requestType: RequestType,
        data: ByteArray,
    ) {
        runCatching {
            saveItem(
                item = item,
                requestType = requestType,
                bytes = data,
            )
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun saveItem(
        item: Item,
        requestType: RequestType,
        bytes: ByteArray,
    ) {
        when (item.type) {
            Type.Image -> {
                val nsData = memScoped { NSData.create(bytes = allocArrayOf(bytes), length = bytes.size.toULong()) }
                val uiImage = UIImage.imageWithData(nsData)!!

                UIImageWriteToSavedPhotosAlbum(uiImage, null, null, null)
            }

            Type.File -> {
                val path = NSHomeDirectory() + "/Documents/FANBOX/${getParentDirName(requestType)}"
                val nsData = memScoped { NSData.create(bytes = allocArrayOf(bytes), length = bytes.size.toULong()) }
                val fileManager = NSFileManager.defaultManager

                if (!fileManager.fileExistsAtPath(path)) {
                    fileManager.createDirectoryAtPath(path, true, null, null)
                }

                NSFileHandle.fileHandleForWritingAtPath(path + item.name)!!.apply {
                    writeData(nsData)
                    closeFile()
                }
            }
        }
    }

    private fun getParentDirName(requestType: RequestType?): String = when (requestType) {
        is RequestType.Image -> "images"
        is RequestType.File -> "files"
        is RequestType.WholePost -> requestType.post?.user?.name ?: "UnknownUser"
        else -> "FANBOX"
    }
}
