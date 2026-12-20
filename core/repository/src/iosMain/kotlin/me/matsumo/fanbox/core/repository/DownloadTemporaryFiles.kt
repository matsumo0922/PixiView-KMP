package me.matsumo.fanbox.core.repository

import io.github.aakira.napier.Napier
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import kotlin.uuid.Uuid

/** プロセスごとに受信用フォルダを分け、初回の受信前に旧セッションだけを回収する。 */
internal object DownloadTemporaryFiles {
    private val manager = NSFileManager.defaultManager
    private val directory by lazy {
        val root = "${NSTemporaryDirectory().trimEnd('/')}/pixiview-downloads"

        removeOldSessions(root)

        "$root/${Uuid.random().toHexString()}"
    }

    fun prepare(): String = directory

    fun current(): String {
        val path = directory
        val created = manager.createDirectoryAtPath(
            path = path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )

        if (!created) Napier.e { "Cannot create temporary download directory" }

        check(created) { "Cannot create temporary download directory" }

        return path
    }

    private fun removeOldSessions(root: String) {
        if (!manager.fileExistsAtPath(root)) return

        val sessions = manager.contentsOfDirectoryAtPath(root, null)
        val sessionName = Regex("[a-f0-9]{32}")

        if (sessions == null) {
            Napier.w { "Cannot enumerate temporary download sessions" }

            return
        }

        for (name in sessions.filterIsInstance<String>()) {
            if (!sessionName.matches(name)) continue

            if (!manager.removeItemAtPath("$root/$name", null)) {
                Napier.w { "Cannot remove temporary download session" }
            }
        }
    }
}
