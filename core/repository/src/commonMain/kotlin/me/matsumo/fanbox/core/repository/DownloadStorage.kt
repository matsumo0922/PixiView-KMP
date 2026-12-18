package me.matsumo.fanbox.core.repository

import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType

internal typealias ChunkTransfer = suspend (suspend (ByteArray) -> Unit) -> Unit

/** 転送中のデータを一時保管し、リクエスト内の転送が完了してから保存する。 */
internal interface DownloadStorage<T> {
    /** [transfer] にチャンクの書き込み先を渡す。中断時は書きかけのデータを破棄する。 */
    suspend fun receive(item: Item, transfer: ChunkTransfer): T

    suspend fun save(
        item: Item,
        requestType: RequestType,
        data: T,
    )

    suspend fun getSaveDirectory(requestType: RequestType): String
}
