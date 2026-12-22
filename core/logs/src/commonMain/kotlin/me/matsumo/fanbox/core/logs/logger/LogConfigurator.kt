package me.matsumo.fanbox.core.logs.logger

import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import me.matsumo.fanbox.core.logs.category.LogCategory
import me.matsumo.fanbox.core.model.Setting
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** 画面と背景の新着確認で送信先と初期化状態を共有する。 */
object LogConfigurator : KoinComponent {
    private val sender: LogSender by inject()
    private val session = LogSession { sender }
    val isConfigured = session.isConfigured

    fun send(logCategory: LogCategory) = session.send(logCategory.properties)

    suspend fun configure(setting: Setting) = session.configure(setting)
}

/** 初回のユーザー情報が確定するまでイベントを保持する。 */
internal class LogSession(private val sender: () -> LogSender) {
    private val configuration = Mutex()
    private val configured = MutableStateFlow(false)
    val isConfigured = configured.asStateFlow()

    // null は送信可能。初期化と送信が競合しても、保留と直接送信の片方だけを実行する。
    private val pending = MutableStateFlow<List<JsonObject>?>(emptyList())

    fun send(log: JsonObject) {
        val previous = pending.getAndUpdate { it?.plus(log) }

        if (previous == null) deliver(log)
    }

    private fun deliver(log: JsonObject) {
        runCatching { sender().sendLog(log) }
            .onFailure { Napier.w { "Analytics delivery failed" } }
    }

    suspend fun configure(setting: Setting) = configuration.withLock {
        initialize(setting)
    }

    private fun initialize(setting: Setting) {
        require(setting.pixiViewId.isNotBlank())

        val destination = sender()
        destination.init(setting)
        pending.getAndUpdate { null }?.forEach(::deliver)

        configured.value = true
    }
}

fun LogCategory.send() = LogConfigurator.send(this)
