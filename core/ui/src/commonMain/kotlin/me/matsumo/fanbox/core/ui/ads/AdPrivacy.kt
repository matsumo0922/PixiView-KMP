package me.matsumo.fanbox.core.ui.ads

import androidx.compose.runtime.staticCompositionLocalOf

/** 同意管理画面への入口。再設定の対象外の場合は null。 */
val LocalPrivacyOptions = staticCompositionLocalOf<(() -> Unit)?> { null }
