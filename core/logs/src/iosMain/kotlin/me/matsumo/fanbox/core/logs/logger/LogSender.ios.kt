package me.matsumo.fanbox.core.logs.logger

import kotlinx.serialization.json.JsonObject
import me.matsumo.fanbox.core.common.util.setCrashReportKey
import me.matsumo.fanbox.core.model.Setting
import kotlin.concurrent.Volatile

/** Swift 側の Firebase Analytics に変換済みのイベントを渡す。 */
interface AnalyticsReporter {
    fun configure(userId: String, properties: Map<String, String>)
    fun logEvent(name: String, parameters: Map<String, Any>)
}

@Volatile
private var analyticsReporter: AnalyticsReporter? = null

/** Swift の送信先を登録する。未登録時のイベントは破棄し、再送しない。 */
fun registerAnalyticsReporter(reporter: AnalyticsReporter?) {
    analyticsReporter = reporter
}

/** iOS の Crashlytics に設定を登録し、Analytics にイベントを送信する。 */
class LogSenderImpl : LogSender {
    override fun init(setting: Setting) {
        for ((name, value) in setting.crashReportKeys()) {
            setCrashReportKey(
                key = name,
                value = value.toString(),
            )
        }
    }

    override fun updateProperties(setting: Setting) {
        analyticsReporter?.configure(
            userId = setting.pixiViewId,
            properties = setting.analyticsUserProperties(),
        )
    }

    override fun sendLog(log: JsonObject) {
        val reporter = analyticsReporter ?: return
        val event = log.prepareAnalyticsEvent()

        reporter.logEvent(event.name, event.parameters)
    }
}
