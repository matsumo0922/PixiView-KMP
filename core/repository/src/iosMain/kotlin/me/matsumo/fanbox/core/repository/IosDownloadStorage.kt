package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import platform.Foundation.NSHomeDirectory
import kotlin.uuid.Uuid

/**
 * 受信データを一時ファイルへ逐次書き込み、画像は写真ライブラリに保存する。
 * 添付ファイルの保存先は選択したフォルダまたは Documents/FANBOX。
 * 単体は files、投稿一括は投稿者別のフォルダに保存し、同名のファイルは上書きしない。
 */
internal class IosDownloadStorage(
    private val selection: AttachmentDirectory? = null,
    private val documents: String = NSHomeDirectory() + "/Documents",
    private val temporaryDirectory: String? = null,
    private val savePhoto: suspend (String) -> Unit = ::savePhotoResource,
) : DownloadStorage<String> {
    override suspend fun getSaveDirectory(requestType: RequestType): String = when (requestType) {
        RequestType.Image -> "Photos"
        else -> selection?.displayName?.first() ?: "Documents/FANBOX"
    }

    override suspend fun receive(item: Item, transfer: ChunkTransfer): String {
        val name = item.downloadFileName(
            baseName = Uuid.random().toHexString(),
        )
        val directory = temporaryDirectory ?: DownloadTemporaryFiles.current()
        val path = "${directory.trimEnd('/')}/$name"

        writeDownload(path, transfer)

        return path
    }

    override suspend fun shouldAwaitForeground(item: Item): Boolean {
        // 設定の読み取り失敗は save で添付単位の失敗として扱う。
        val needsForeground = when (item.type) {
            Type.Image -> !hasPhotoAccess()
            Type.File -> folderResult { selection?.current() }.getOrNull() != null
        }

        return needsForeground && withContext(Dispatchers.Main.immediate) { !isForeground() }
    }

    override suspend fun save(
        item: Item,
        requestType: RequestType,
        data: String,
    ) {
        try {
            currentCoroutineContext().ensureActive()

            val token = if (item.type == Type.File) selection?.current() else null
            val target = attachmentTarget(
                type = item.type,
                request = requestType,
                hasSelection = token != null,
            )

            when (target) {
                AttachmentTarget.Photos -> savePhoto(data)

                AttachmentTarget.Selected -> requireNotNull(selection).save(
                    token = requireNotNull(token),
                    source = data,
                    directory = requestType.directoryName(),
                    fileName = item.downloadFileName(item.name),
                )

                AttachmentTarget.Default -> moveDownload(
                    path = data,
                    documents = documents,
                    directory = requestType.directoryName(),
                    fileName = item.downloadFileName(item.name),
                )
            }
        } finally {
            discard(data)
        }
    }

    override fun discard(data: String) = removeDownload(data)
}
