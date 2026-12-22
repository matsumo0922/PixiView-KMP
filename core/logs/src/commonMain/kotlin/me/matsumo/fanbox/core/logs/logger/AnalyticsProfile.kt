package me.matsumo.fanbox.core.logs.logger

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.matsumo.fanbox.core.model.LoginState

/** OS と認証が確定した時点の属性。利用者の識別子や行動履歴は保持しない。 */
internal enum class Attribute(val key: String, val options: Set<String>) {
    Notification("notification_permission", setOf("unknown", "enabled", "disabled")),
    Login("login_state", setOf("unknown", "logged_in", "logged_out")),
    Library("library_mode", setOf("unknown", "simplified", "normal")),
}

/** 初期化前の更新も保持し、設定の再読と独立に値を管理する。 */
class AnalyticsProfile(
    private val changed: () -> Unit = {},
) {
    private val values = MutableStateFlow(Attribute.entries.associate { it.key to "unknown" })
    internal val snapshot: Map<String, String> get() = values.value

    fun permission(enabled: Boolean) {
        set(Attribute.Notification, if (enabled) "enabled" else "disabled")
    }

    fun login(state: LoginState) {
        when (state) {
            is LoginState.LoggedIn -> set(Attribute.Login, "logged_in")
            LoginState.LoggedOut -> set(Attribute.Login, "logged_out")
            else -> Unit
        }
    }

    fun library(simplified: Boolean?) {
        val mode = when (simplified) {
            true -> "simplified"
            false -> "normal"
            null -> "unknown"
        }

        set(Attribute.Library, mode)
    }

    private fun set(attribute: Attribute, value: String) {
        if (values.value[attribute.key] == value) return

        values.update { it + (attribute.key to value) }
        changed()
    }
}

val analyticsProfile = AnalyticsProfile { LogConfigurator.refresh() }
