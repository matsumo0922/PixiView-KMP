package me.matsumo.fanbox.core.repository

import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType

internal typealias ChunkTransfer = suspend (suspend (ByteArray) -> Unit) -> Unit

/** 転送中のデータを一時保管し、リクエスト内の転送が完了してから保存する。 */
internal interface DownloadStorage<T> {
    /** [transfer] にチャンクの書き込み先を渡す。中断時は書きかけのデータを破棄する。 */
    suspend fun receive(item: Item, transfer: ChunkTransfer): T

    /** 前面での操作が必要な場合は、受信済みデータの所有権を移す前に待機する。 */
    suspend fun shouldAwaitForeground(item: Item): Boolean = false

    /** 保存失敗時は例外を伝え、結果にかかわらず一時データを破棄する。 */
    suspend fun save(
        item: Item,
        requestType: RequestType,
        data: T,
    )

    /** リクエストの中断で保存に進まなかった受信済みデータを破棄する。 */
    fun discard(data: T)

    suspend fun getSaveDirectory(requestType: RequestType): String
}
