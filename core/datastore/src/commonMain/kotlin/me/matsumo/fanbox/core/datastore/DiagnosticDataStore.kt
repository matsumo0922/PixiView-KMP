package me.matsumo.fanbox.core.datastore

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * PoP の診断に使う記録の保存先。
 *
 * ログインの WebView が開いた URL は、ログインの後にアプリが再起動しても診断に含められるよう保存する。
 * 診断用の鍵を FANBOX に登録したかは、次の診断で再検証を試せるよう保存する。
 * 診断の結果は、鍵の操作の後にアプリが終了しても途中までの結果をコピーできるよう保存する。
 */
class DiagnosticDataStore(preferenceHelper: PreferenceHelper) {
    private val preference = preferenceHelper.create(PreferencesName.DIAGNOSTIC)

    suspend fun appendLoginNavigation(entry: String) {
        preference.edit {
            val current = it[loginNavigationsKey]?.split('\n').orEmpty()
            it[loginNavigationsKey] = (current + entry).takeLast(MAX_LOGIN_NAVIGATIONS).joinToString("\n")
        }
    }

    suspend fun loginNavigations(): List<String> = preference.data
        .map { it[loginNavigationsKey]?.split('\n').orEmpty() }
        .first()

    suspend fun setPopKeyRegistered(isRegistered: Boolean) {
        preference.edit { it[popKeyRegisteredKey] = isRegistered }
    }

    suspend fun isPopKeyRegistered(): Boolean = preference.data
        .map { it[popKeyRegisteredKey] ?: false }
        .first()

    suspend fun saveReport(report: String) {
        preference.edit { it[reportKey] = report }
    }

    suspend fun savedReport(): String? = preference.data
        .map { it[reportKey] }
        .first()

    private companion object {
        const val MAX_LOGIN_NAVIGATIONS = 40

        val loginNavigationsKey = stringPreferencesKey("login_navigations")
        val popKeyRegisteredKey = booleanPreferencesKey("pop_key_registered")
        val reportKey = stringPreferencesKey("report")
    }
}
