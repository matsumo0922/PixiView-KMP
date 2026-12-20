package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.CancellationException
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType

/** 投稿一括でも画像は写真に保存し、添付だけを投稿者別に分類する。 */
internal enum class AttachmentTarget {
    Photos,
    Default,
    Selected,
}

internal fun attachmentTarget(
    type: Type,
    request: RequestType,
    hasSelection: Boolean,
): AttachmentTarget = when {
    type == Type.Image || request == RequestType.Image -> AttachmentTarget.Photos
    hasSelection -> AttachmentTarget.Selected
    else -> AttachmentTarget.Default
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

internal inline fun <T : FolderAccess> T.writeAttachment(refresh: (String) -> Unit, write: (T) -> Unit) {
    withAccess { folder ->
        if (folder.isStale) refresh(folder.bookmark())

        write(folder)
    }
}
