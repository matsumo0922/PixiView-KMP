package me.matsumo.fanbox.core.logs.logger

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.matsumo.fanbox.core.model.Setting
import kotlin.test.Test
import kotlin.test.assertEquals

/** Android の送信形式を両 OS の共通変換で維持する。 */
class AnalyticsEventTest {
    @Test
    fun buildsEventNameAndPreservesParameterTypes() {
        val log = buildJsonObject {
            put("event_category", "posts")
            put("event_name", "download")
            put("count", 42)
            put("ratio", 1.5)
            put("is_success", false)
            put("post_id", "00123")
            put("price", "2.75")
            put("extension", "gif")
        }
        val event = log.toAnalyticsEvent()

        assertEquals("posts_download", event.name)
        assertEquals(
            expected = mapOf(
                "count" to 42L,
                "ratio" to 1.5,
                "is_success" to "false",
                "post_id" to "00123",
                "price" to "2.75",
                "extension" to "gif",
            ),
            actual = event.parameters,
        )
    }

    @Test
    fun omitsNullAndLimitsTextWithoutSplittingSurrogatePairs() {
        val prefix = "あ".repeat(99) + "😀"
        val log = buildJsonObject {
            put("new_value", prefix + "余")
            put("old_value", prefix)
            put("unsubscribe_detected_at_millis", JsonNull)
        }

        assertEquals(
            expected = mapOf("new_value" to prefix, "old_value" to prefix),
            actual = log.toAnalyticsEvent().parameters,
        )
    }

    @Test
    fun mapsEachFlagIndependently() {
        val setting = Setting.default()

        for ((name, enabled) in mapOf(
            "is_plus" to setting.copy(isPlusMode = true),
            "is_developer" to setting.copy(isDeveloperMode = true),
            "is_tester" to setting.copy(isTestUser = true),
        )) {
            assertEquals(
                expected = setOf(name),
                actual = enabled.analyticsUserProperties().filterValues { it }.keys,
            )
        }
    }

    @Test
    fun preservesCrashReportKeyNamesAndBooleanValues() {
        val setting = Setting.default().copy(
            pixiViewId = "test-id",
            isUseAppLock = true,
            isUseDynamicColor = false,
            isUseGridMode = true,
            isUseInfinityPostDetail = false,
            isDefaultFollowTabInHome = true,
            isHideAdultContents = false,
            isOverrideAdultContents = true,
            isHideRestricted = false,
            isTestUser = true,
            isPlusMode = false,
            isDeveloperMode = true,
        )

        assertEquals(
            expected = mapOf(
                "pixiViewId" to "test-id",
                "isUseAppLock" to true,
                "isUseDynamicColor" to false,
                "isUseGridMode" to true,
                "isUseInfinityPostDetail" to false,
                "isDefaultFollowTabInHome" to true,
                "isHideAdultContents" to false,
                "isOverrideAdultContents" to true,
                "isHideRestricted" to false,
                "isTestUser" to true,
                "isPlusMode" to false,
                "isDeveloperMode" to true,
            ),
            actual = setting.crashReportKeys(),
        )
    }
}
