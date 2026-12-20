package me.matsumo.fanbox.core.repository

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.aakira.napier.Napier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.logs.category.SettingsLog
import me.matsumo.fanbox.core.logs.logger.LogConfigurator
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item.Type
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask

/** 画像と添付の選択を独立して保持し、保存失敗の案内は共通で管理する。 */
class DownloadDirectories {
    private val pending = MutableStateFlow(false)
    val failure = pending.asStateFlow()

    val images = DownloadDirectory(Type.Image, pending)
    val files = DownloadDirectory(Type.File, pending)

    internal fun directory(type: Type): DownloadDirectory = when (type) {
        Type.Image -> images
        Type.File -> files
    }

    fun acknowledge() {
        pending.value = false
    }
}

/** 種類ごとにファイル共有の対象外でブックマークと表示状態を管理する。 */
class DownloadDirectory internal constructor(private val type: Type, private val pending: MutableStateFlow<Boolean>) {
    private val bookmark = stringPreferencesKey("bookmark")
    private val name = stringPreferencesKey("name")
    private val invalid = booleanPreferencesKey("invalid")
    private val store = PreferenceDataStoreFactory.createWithPath(produceFile = {
        val root = NSFileManager.defaultManager.URLForDirectory(
            directory = NSApplicationSupportDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null,
        )

        val fileName = when (type) {
            Type.Image -> "images.preferences_pb"
            Type.File -> "attachments.preferences_pb"
        }

        "${requireNotNull(root?.path)}/$fileName".toPath()
    })

    val displayName = store.data.map { it[name] }.catch { emit(null) }
    val requiresSelection = store.data.map { it[invalid] == true }.catch { emit(true) }

    suspend fun select(url: NSURL?): Boolean = withContext(Dispatchers.IO) {
        folderResult { change(url) }.isSuccess
    }

    private suspend fun change(url: NSURL?) {
        val token = url?.let { ExternalFolder(it).withAccess { folder -> folder.bookmark() } }
        var wasSelected = false

        store.edit { values ->
            wasSelected = values[bookmark] != null
            values.clear()

            if (token != null) {
                writeSelection(
                    values = values,
                    token = token,
                    label = url.lastPathComponent.orEmpty(),
                )
            }
        }

        val change = folderChange(
            wasSelected = wasSelected,
            isSelected = token != null,
        ) ?: return

        if (!LogConfigurator.isConfigured.value) return

        SettingsLog.update(
            propertyName = when (type) {
                Type.Image -> "imageDirectory"
                Type.File -> "attachmentDirectory"
            },
            oldValue = change.first,
            newValue = change.second,
        ).send()
    }

    private fun writeSelection(
        values: MutablePreferences,
        token: String,
        label: String,
    ) {
        values[bookmark] = token
        values[name] = label
    }

    internal suspend fun current(): String? = folderResult {
        store.data.first()[bookmark]
    }.onFailure {
        logFolderFailure("selection", FolderError.Storage)
        pending.value = true
    }.getOrThrow()

    internal suspend fun save(
        token: String,
        source: String,
        directory: String,
        fileName: String,
    ) = withContext(Dispatchers.IO) {
        var hasStartedWriting = false
        var currentToken = token
        val result = folderResult {
            currentCoroutineContext().ensureActive()

            resolveFolder(token).writeToFolder(
                refresh = { replacement ->
                    update(token, replacement)
                    currentToken = replacement
                },
                write = { folder ->
                    hasStartedWriting = true
                    folder.copy(
                        source = source,
                        directory = directory,
                        name = fileName,
                    )
                },
            )
        }

        result.onFailure { failure ->
            handleFailure(
                failure = failure,
                token = token,
                hasStartedWriting = hasStartedWriting,
            )
        }.getOrThrow()

        // コピーが完了した項目を、状態の更新失敗だけで再ダウンロードさせない。
        folderResult { clearInvalid(currentToken) }.onFailure { Napier.w { "Cannot refresh download selection state" } }
        Unit
    }

    private suspend fun handleFailure(
        failure: Throwable,
        token: String,
        hasStartedWriting: Boolean,
    ) {
        val reason = (failure as? FolderFailure)?.reason ?: FolderError.Storage

        currentCoroutineContext().ensureActive()
        logFolderFailure("save", reason)

        if (shouldNotifyFailure(reason)) pending.value = true

        if (needsReselection(reason, hasStartedWriting)) folderResult { update(token, null) }.getOrThrow()
    }

    private suspend fun clearInvalid(token: String) {
        val snapshot = store.data.first()

        if (snapshot[invalid] != true || snapshot[bookmark] != token) return

        store.edit { values ->
            if (values[bookmark] == token) values.remove(invalid)
        }
    }

    private suspend fun update(token: String, replacement: String?) {
        store.edit { values ->
            // 遅れて完了した旧フォルダの処理で、新しい選択を上書きしない。
            if (values[bookmark] != token) return@edit

            if (replacement == null) {
                values[invalid] = true
            } else {
                values[bookmark] = replacement
            }
        }
    }
}
