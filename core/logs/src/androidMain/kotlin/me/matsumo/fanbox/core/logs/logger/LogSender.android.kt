package me.matsumo.fanbox.core.logs.logger

import android.annotation.SuppressLint
import android.content.Context
import com.google.firebase.Firebase
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.analytics.ParametersBuilder
import com.google.firebase.analytics.logEvent
import com.google.firebase.crashlytics.KeyValueBuilder
import com.google.firebase.crashlytics.crashlytics
import com.google.firebase.crashlytics.setCustomKeys
import kotlinx.serialization.json.JsonObject
import me.matsumo.fanbox.core.model.Setting

// 通信権限は host の AndroidManifest.xml で宣言し、この SDK 呼び出しに適用する。
@SuppressLint("MissingPermission")
class LogSenderImpl(context: Context) : LogSender {

    private val analytics = FirebaseAnalytics.getInstance(context)

    override fun init(setting: Setting) {
        Firebase.crashlytics.setCustomKeys {
            for ((name, value) in setting.crashReportKeys()) {
                addKey(name, value)
            }
        }
    }

    override fun updateProperties(setting: Setting) {
        analytics.setUserId(setting.pixiViewId)
        for ((name, value) in setting.analyticsUserProperties()) {
            analytics.setUserProperty(name, value)
        }
    }

    override fun sendLog(log: JsonObject) {
        val event = log.prepareAnalyticsEvent()

        analytics.logEvent(event.name) {
            for ((name, value) in event.parameters) {
                addParameter(name, value)
            }
        }
    }

    private fun KeyValueBuilder.addKey(name: String, value: Any) {
        when (value) {
            is Boolean -> key(name, value)

            is String -> key(
                key = name,
                value = value,
            )
        }
    }

    private fun ParametersBuilder.addParameter(name: String, value: Any) {
        when (value) {
            is Long -> param(name, value)

            is Double -> param(name, value)

            is String -> param(
                key = name,
                value = value,
            )
        }
    }
}
