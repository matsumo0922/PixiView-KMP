package me.matsumo.fanbox.core.ui.extensition

import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/** 外部リンクの送信内容にクエリとフラグメントを含めず、実際の成否を記録する。 */
class OpenUrlLogTest {
    @Test
    fun dropsQueryAndFragmentOnFailure() {
        val log = openUrlLog(
            url = "https://example.org/a%3Fb?token=secret#private",
            referrer = "home",
            isSuccess = false,
        )

        assertEquals(
            expected = "https://example.org/a%3Fb",
            actual = log.properties.getValue("url").jsonPrimitive.content,
        )
        assertEquals(
            expected = "home",
            actual = log.properties.getValue("referrer").jsonPrimitive.content,
        )
        assertEquals(
            expected = "false",
            actual = log.properties.getValue("is_success").jsonPrimitive.content,
        )
    }

    @Test
    fun dropsFragmentWithoutQueryOnSuccess() {
        val log = openUrlLog(
            url = "https://example.org/page#private",
            referrer = "home",
            isSuccess = true,
        )

        assertEquals(
            expected = "https://example.org/page",
            actual = log.properties.getValue("url").jsonPrimitive.content,
        )
        assertEquals(
            expected = "true",
            actual = log.properties.getValue("is_success").jsonPrimitive.content,
        )
    }
}
