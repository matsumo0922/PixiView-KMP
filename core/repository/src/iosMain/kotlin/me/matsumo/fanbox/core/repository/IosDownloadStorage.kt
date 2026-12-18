package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSTemporaryDirectory
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.Uuid

/**
 * 受信データを一時ファイルへ逐次書き込み、画像は写真ライブラリに保存する。
 * 添付ファイルは Documents/FANBOX 配下の files または投稿者名のフォルダに移動し、同名のファイルは上書きしない。
 */
internal class IosDownloadStorage(
    private val documents: String = NSHomeDirectory() + "/Documents",
    private val temporaryDirectory: String = NSTemporaryDirectory(),
    private val savePhoto: suspend (String) -> Unit = ::savePhotoResource,
) : DownloadStorage<String> {
    override suspend fun getSaveDirectory(requestType: RequestType): String = "Unknown"

    override suspend fun receive(item: Item, transfer: ChunkTransfer): String {
        val name = item.downloadFileName(
            baseName = Uuid.random().toHexString(),
        )
        val path = "${temporaryDirectory.trimEnd('/')}/$name"

        writeDownload(path, transfer)

        return path
    }

    override suspend fun save(
        item: Item,
        requestType: RequestType,
        data: String,
    ) {
        try {
            currentCoroutineContext().ensureActive()

            when (item.type) {
                Type.Image -> savePhoto(data)

                Type.File -> moveDownload(
                    path = data,
                    documents = documents,
                    directory = requestType.directoryName(),
                    fileName = item.downloadFileName(item.name),
                )
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Napier.e(exception) { "Failed to save download: ${item.name}" }
        } finally {
            removeDownload(data)
        }
    }
}
