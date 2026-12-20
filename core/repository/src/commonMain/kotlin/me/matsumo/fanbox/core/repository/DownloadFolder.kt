package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CancellationException
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type

/** 選択先がない場合は画像を写真ライブラリ、添付をアプリ内に保存する。 */
internal enum class DownloadTarget {
    Photos,
    Default,
    Selected,
}

internal fun Type.downloadTarget(hasSelection: Boolean): DownloadTarget = when {
    hasSelection -> DownloadTarget.Selected
    this == Type.Image -> DownloadTarget.Photos
    else -> DownloadTarget.Default
}

internal fun DownloadTarget.requiresForeground(hasPhotoAccess: () -> Boolean): Boolean = when (this) {
    DownloadTarget.Selected -> true
    DownloadTarget.Photos -> !hasPhotoAccess()
    DownloadTarget.Default -> false
}

internal fun folderChange(wasSelected: Boolean, isSelected: Boolean): Pair<String, String>? = when {
    wasSelected == isSelected -> null
    isSelected -> "default" to "selected"
    else -> "selected" to "default"
}

/** 解決したフォルダへのアクセス権。スコープ内でのみブックマークを生成する。 */
internal interface FolderAccess {
    val isStale: Boolean
    fun start(): Boolean
    fun stop()
    fun bookmark(): String
}

/** 外部のパスを例外の原因やメッセージに含めないため、分類だけを伝える。 */
internal class FolderFailure(val reason: FolderError) : Exception(reason.name)

/** ルートの消失が確定した場合だけ再選択を求める。 */
internal enum class FolderError {
    MissingRoot,
    Access,
    Bookmark,
    Coordination,
    Collision,
    Write,
    Storage,
}

internal fun needsReselection(reason: FolderError, hasStartedWriting: Boolean): Boolean {
    val isMissing = reason == FolderError.MissingRoot

    return isMissing && !hasStartedWriting
}

internal fun shouldNotifyFailure(reason: FolderError): Boolean = reason != FolderError.Collision

internal inline fun <T> folderResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: FolderFailure) {
    Result.failure(failure)
} catch (_: Exception) {
    Result.failure(FolderFailure(FolderError.Storage))
}

internal inline fun <T : FolderAccess, R> T.withAccess(block: (T) -> R): R {
    if (!start()) throw FolderFailure(FolderError.Access)

    try {
        return block(this)
    } finally {
        stop()
    }
}

internal inline fun <T : FolderAccess> T.writeToFolder(refresh: (String) -> Unit, write: (T) -> Unit) {
    withAccess { folder ->
        if (folder.isStale) refresh(folder.bookmark())

        write(folder)
    }
}
