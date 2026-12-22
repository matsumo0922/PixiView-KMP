package me.matsumo.fanbox.core.logs.logger

import io.github.aakira.napier.Napier
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.matsumo.fanbox.core.model.Setting

/** Firebase Analytics に渡すイベント名と Long・Double・String のパラメータ。 */
internal data class AnalyticsEvent(val name: String, val parameters: Map<String, Any>)

internal fun JsonObject.prepareAnalyticsEvent(): AnalyticsEvent {
    val event = toAnalyticsEvent()

    Napier.d { event.debugMessage() }

    return event
}

private fun AnalyticsEvent.debugMessage(): String {
    val values = parameters.mapValues { (_, value) ->
        if (value is Number) JsonPrimitive(value) else JsonPrimitive(value.toString())
    }

    return "Analytics: $name ${JsonObject(values)}"
}

internal fun JsonObject.toAnalyticsEvent(): AnalyticsEvent {
    val category = get("event_category")?.jsonPrimitive?.content
    val event = get("event_name")?.jsonPrimitive?.content
    val parameters = filter { (key, element) ->
        val metadata = key == "event_category" || key == "event_name"

        !metadata && element != JsonNull
    }.mapValues { (_, element) ->
        val value = element.jsonPrimitive

        if (value.isString) value.content.limitLength() else value.longOrNull ?: value.doubleOrNull ?: value.content
    }

    return AnalyticsEvent(
        name = "${category}_$event",
        parameters = parameters,
    )
}

// サロゲートペアの途中で切らず、先頭の 100 コードポイントを送る。
private fun String.limitLength(): String {
    if (length <= 100) return this

    var end = 0
    var count = 0
    while (end < length && count < 100) {
        end += if (hasSurrogatePairAt(end)) 2 else 1
        count++
    }

    return substring(0, end)
}

internal fun Setting.analyticsUserProperties(): Map<String, String> = mapOf(
    "is_plus" to isPlusMode.toString(),
    "is_developer" to isDeveloperMode.toString(),
    "is_tester" to isTestUser.toString(),
) + analyticsProfile.snapshot

internal fun Setting.crashReportKeys(): Map<String, Any> = mapOf(
    "pixiViewId" to pixiViewId,
    "isUseAppLock" to isUseAppLock,
    "isUseDynamicColor" to isUseDynamicColor,
    "isUseGridMode" to isUseGridMode,
    "isUseInfinityPostDetail" to isUseInfinityPostDetail,
    "isDefaultFollowTabInHome" to isDefaultFollowTabInHome,
    "isHideAdultContents" to isHideAdultContents,
    "isOverrideAdultContents" to isOverrideAdultContents,
    "isHideRestricted" to isHideRestricted,
    "isTestUser" to isTestUser,
    "isPlusMode" to isPlusMode,
    "isDeveloperMode" to isDeveloperMode,
)
