package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSTemporaryDirectory
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.Uuid

/** 転送完了から保存開始まで、リクエスト中断時の削除処理を保持する一時ファイル。 */
internal class TemporaryDownload(val path: String, val cleanup: DisposableHandle?)

/** 受信データを一時ファイルへ逐次書き込み、写真ライブラリまたは Documents に保存する。 */
internal class IosDownloadStorage(
    private val documents: String = NSHomeDirectory() + "/Documents",
    private val temporaryDirectory: String = NSTemporaryDirectory(),
    private val savePhoto: suspend (String) -> Unit = ::savePhotoResource,
) : DownloadStorage<TemporaryDownload> {
    override suspend fun getSaveDirectory(requestType: RequestType): String = "Unknown"

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun receive(item: Item, transfer: ChunkTransfer): TemporaryDownload {
        val name = item.downloadFileName(
            baseName = Uuid.random().toHexString(),
        )
        val path = "${temporaryDirectory.trimEnd('/')}/$name"

        writeDownload(path, transfer)

        // 各転送は async で実行する。兄弟の転送待ちや別の保存中に親が終了すると save が呼ばれない。
        val request = currentCoroutineContext().job.parent
        val cleanup = request?.invokeOnCompletion { removeDownload(path) }

        return TemporaryDownload(path, cleanup)
    }

    override suspend fun save(
        item: Item,
        requestType: RequestType,
        data: TemporaryDownload,
    ) {
        data.cleanup?.dispose()

        try {
            currentCoroutineContext().ensureActive()

            when (item.type) {
                Type.Image -> savePhoto(data.path)

                Type.File -> moveDownload(
                    path = data.path,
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
            removeDownload(data.path)
        }
    }
}
