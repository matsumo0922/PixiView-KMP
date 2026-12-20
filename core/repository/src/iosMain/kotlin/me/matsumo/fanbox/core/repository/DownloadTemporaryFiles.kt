package me.matsumo.fanbox.core.repository

import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import kotlin.uuid.Uuid

/** プロセスごとに受信用フォルダを分け、初回の受信前に旧セッションだけを回収する。 */
internal object DownloadTemporaryFiles {
    private val manager = NSFileManager.defaultManager
    private val directory = lazy {
        val root = "${NSTemporaryDirectory().trimEnd('/')}/pixiview-downloads"

        removeOldSessions(root)

        "$root/${Uuid.random().toHexString()}"
    }

    fun prepare() {
        directory.value
    }

    fun current(): String {
        val path = directory.value
        val created = manager.createDirectoryAtPath(
            path = path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )

        check(created) { "Cannot create temporary download directory" }

        return path
    }

    private fun removeOldSessions(root: String) {
        val sessions = manager.contentsOfDirectoryAtPath(root, null).orEmpty()

        for (name in sessions.filterIsInstance<String>()) {
            if (!Regex("[a-f0-9]{32}").matches(name)) continue

            manager.removeItemAtPath("$root/$name", null)
        }
    }
}
