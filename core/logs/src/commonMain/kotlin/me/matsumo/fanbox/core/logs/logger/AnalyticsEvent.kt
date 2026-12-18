package me.matsumo.fanbox.core.logs.logger

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.matsumo.fanbox.core.model.Setting

/** Firebase Analytics に渡すイベント名と Long・Double・String のパラメータ。 */
internal data class AnalyticsEvent(val name: String, val parameters: Map<String, Any>)

internal fun JsonObject.toAnalyticsEvent(): AnalyticsEvent {
    val category = get("event_category")?.jsonPrimitive?.content
    val event = get("event_name")?.jsonPrimitive?.content
    val parameters = mapValues { (_, element) ->
        val value = element.jsonPrimitive

        value.longOrNull ?: value.doubleOrNull ?: value.content
    }

    return AnalyticsEvent(
        name = "${category}_$event",
        parameters = parameters,
    )
}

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
