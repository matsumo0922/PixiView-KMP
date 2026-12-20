package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSLog
import platform.Foundation.NSURL
import platform.Photos.PHAccessLevelAddOnly
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHPhotoLibrary
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal fun isPhotoPermissionUndetermined(): Boolean = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelAddOnly) == PHAuthorizationStatusNotDetermined

/** 追加権限を確認し、受信した画像をデコードせずに写真ライブラリへ保存する。 */
internal suspend fun savePhotoResource(path: String) {
    val status = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelAddOnly)

    check(status == PHAuthorizationStatusAuthorized) { "Photo library add access denied: $status" }

    val url = NSURL.fileURLWithPath(path)

    // PhotoKit の変更要求は取り消せない。キャンセル時も完了通知まで一時ファイルを保持する。
    val result = suspendCoroutine { continuation ->
        PHPhotoLibrary.sharedPhotoLibrary().performChanges(
            changeBlock = { addPhoto(url) },
            completionHandler = { success, error ->
                continuation.resume(
                    value = if (success) null else error?.let { "${it.domain} ${it.code}" } ?: "Unknown PhotoKit error",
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

/** 許可要求の直前に前面を確認し、背景へ移っていれば保存開始前に待機する。 */
internal suspend fun preparePhotoPermission(): Boolean = withContext(Dispatchers.Main.immediate) {
    if (!isForeground()) {
        NSLog("DownloadSession: waiting for photo permission in foreground")

        return@withContext false
    }

    suspendCancellableCoroutine { continuation ->
        PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelAddOnly) {
            continuation.resume(true)
        }
    }
}
