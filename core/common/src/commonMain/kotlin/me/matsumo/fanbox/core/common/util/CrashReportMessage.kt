package me.matsumo.fanbox.core.common.util

/**
 * 例外の本文には認証情報や URL が含まれ得るため、既知の診断の種類だけを返す。
 * 既知の接頭辞に続く値や、形式が不明な本文は送信しない。
 */
internal fun crashReportMessage(message: String?): String = when {
    message == null -> ""
    message.startsWith("FANBOX PoP. ") -> "FANBOX PoP"
    message.startsWith("FANBOX forbidden. ") -> "FANBOX forbidden"
    message.startsWith("FANBOX list item schema mismatch. ") -> "FANBOX list item schema mismatch"
    message.startsWith("Login check failed. ") -> "Login check failed"
    message.startsWith("Guest load failed (") -> "Guest load failed"
    message.startsWith("Guest rejected the ") -> "Guest rejected response"
    message.startsWith("Guest ") -> "Guest operation failed"
    else -> ""
}
