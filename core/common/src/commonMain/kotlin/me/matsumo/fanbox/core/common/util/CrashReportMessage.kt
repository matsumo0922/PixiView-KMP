package me.matsumo.fanbox.core.common.util

/** iOS ではアプリが組み立てた診断だけを本文ごと送信し、任意の例外の本文は参照しない。 */
internal fun crashReportMessage(exception: Throwable, isDiagnostic: Boolean): String = if (isDiagnostic) exception.message.orEmpty() else ""
