package me.matsumo.fanbox.core.repository

import me.matsumo.fanbox.core.model.FanboxDownloadItems.Item
import me.matsumo.fanbox.core.model.FanboxDownloadItems.RequestType

internal fun RequestType.directoryName(): String = when (this) {
    RequestType.Image -> "images"
    RequestType.File -> "files"
    is RequestType.WholePost -> creatorDirectory(post?.user?.name)
}

internal fun creatorDirectory(name: String?): String = name
    .orEmpty()
    .split('/', '\\')
    .map { it.pathComponent() }
    .filter { it.isNotEmpty() }
    .joinToString("_")
    .ifBlank { "UnknownUser" }

internal fun Item.downloadFileName(baseName: String): String {
    val base = baseName.pathComponent().ifBlank { "file" }
    val suffix = extension.pathComponent()

    return if (suffix.isBlank()) base else "$base.$suffix"
}

private fun String.pathComponent(): String = replace(
    regex = Regex("""[/\\:\p{Cc}]"""),
    replacement = "_",
).trim { it == '.' || it.isWhitespace() }
