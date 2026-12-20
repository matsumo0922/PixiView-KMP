package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import platform.Foundation.NSHomeDirectory
import kotlin.uuid.Uuid

/**
 * 画像と添付をそれぞれの選択先に保存する。既定は写真ライブラリと Documents/FANBOX。
 * フォルダへの保存は単体を images または files、投稿一括を投稿者別に分類し、上書きしない。
 */
internal class IosDownloadStorage(
    private val selection: DownloadDirectories? = null,
    private val documents: String = NSHomeDirectory() + "/Documents",
    private val temporaryDirectory: String? = null,
    private val savePhoto: suspend (String) -> Unit = ::savePhotoResource,
) : DownloadStorage<String> {
    override suspend fun getSaveDirectory(requestType: RequestType): String = when (requestType) {
        RequestType.Image -> selection?.images?.displayName?.first() ?: "Photos"
        else -> selection?.files?.displayName?.first() ?: "Documents/FANBOX"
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
        // 設定を読み取れない場合は save で項目単位の失敗として扱う。
        val token = folderResult { selection?.directory(item.type)?.current() }.getOrElse { return false }
        val target = item.type.downloadTarget(
            hasSelection = token != null,
        )

        return target.requiresForeground(::hasPhotoAccess) && withContext(Dispatchers.Main.immediate) { !isForeground() }
    }

    override suspend fun save(
        item: Item,
        requestType: RequestType,
        data: String,
    ) {
        try {
            currentCoroutineContext().ensureActive()

            val directory = selection?.directory(item.type)
            val token = directory?.current()
            val target = item.type.downloadTarget(
                hasSelection = token != null,
            )

            when (target) {
                DownloadTarget.Photos -> savePhoto(data)

                DownloadTarget.Selected -> requireNotNull(directory).save(
                    token = requireNotNull(token),
                    source = data,
                    directory = requestType.directoryName(),
                    fileName = item.downloadFileName(item.name),
                )

                DownloadTarget.Default -> moveDownload(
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
