package me.matsumo.fanbox.core.common.util

/** 任意の例外を記録する。iOS では例外の本文を送信しない。 */
expect fun recordException(exception: Throwable)

/**
 * アプリが組み立てた診断を本文ごと記録する。
 * 診断には認証情報、未加工の URL、外部の例外メッセージを含めない。
 */
expect fun recordDiagnostic(exception: Throwable)

/** クラッシュレポートに添える値を設定する。以降に記録されるクラッシュと non-fatal に [key] の [value] が付く。 */
expect fun setCrashReportKey(key: String, value: String)
