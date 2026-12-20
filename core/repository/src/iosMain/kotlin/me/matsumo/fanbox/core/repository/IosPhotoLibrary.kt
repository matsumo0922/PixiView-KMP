package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHPhotoLibrary
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal fun hasPhotoAccess(): Boolean = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelAddOnly) == PHAuthorizationStatusAuthorized

/** 追加権限を確認し、受信した画像をデコードせずに写真ライブラリへ保存する。 */
internal suspend fun savePhotoResource(path: String) {
    if (!hasPhotoAccess()) requestPhotoAccess()

    val url = NSURL.fileURLWithPath(path)

    // PhotoKit の変更要求は取り消せない。キャンセル時も完了通知まで一時ファイルを保持する。
    val result = suspendCoroutine { continuation ->
        PHPhotoLibrary.sharedPhotoLibrary().performChanges(
            changeBlock = { addPhoto(url) },
            completionHandler = { success, error ->
                continuation.resume(
                    value = if (success) null else error?.localizedDescription ?: "Unknown PhotoKit error",
                )
            },
        )
    }

    currentCoroutineContext().ensureActive()
    if (result != null) error("Photo library save failed: $result")
}

private fun addPhoto(url: NSURL) {
    PHAssetCreationRequest.creationRequestForAsset().addResourceWithType(
        type = PHAssetResourceTypePhoto,
        fileURL = url,
        options = null,
    )
}

private suspend fun requestPhotoAccess() = withContext(Dispatchers.Main.immediate) {
    check(isForeground()) { "Photo authorization requires foreground" }

    val status = suspendCancellableCoroutine { continuation ->
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) {
            continuation.resume(it)
        }
    }

    check(status == PHAuthorizationStatusAuthorized) { "Photo library add access denied: $status" }
}
