package me.matsumo.fanbox.core.ui.extensition

import kotlin.test.Test
import kotlin.test.assertEquals

/** iOS のリンク遷移で、外部アプリが必要な操作と通常の閲覧を区別する。 */
class WebDestinationTest {
    @Test
    fun validatesWebLinksBeforeRouting() {
        checkTarget(
            expected = WebDestination.Invalid,
            scheme = null,
        )
        checkTarget(
            expected = WebDestination.Invalid,
            host = "",
        )
        checkTarget(
            expected = WebDestination.Invalid,
            host = null,
            external = true,
        )
    }

    @Test
    fun handlesSchemeAndStoreHostsIgnoringCase() {
        checkTarget(
            expected = WebDestination.External,
            scheme = "mailto",
            host = null,
        )
        checkTarget(
            expected = WebDestination.External,
            scheme = "tel",
            host = null,
        )
        checkTarget(
            expected = WebDestination.External,
            host = "APPS.APPLE.com",
        )
        checkTarget(
            expected = WebDestination.External,
            host = "play.google.com",
        )
        checkTarget(
            expected = WebDestination.InApp,
            host = "apps.apple.com.example.org",
        )
        checkTarget(
            expected = WebDestination.InApp,
            scheme = "HTTP",
            host = "github.com",
        )
    }

    @Test
    fun accountAndPlanPagesRequireExactHostAndPath() {
        checkTarget(
            expected = WebDestination.External,
            path = "/user/settings",
        )
        checkTarget(
            expected = WebDestination.External,
            path = "/notifications/settings/",
        )
        checkTarget(
            expected = WebDestination.External,
            path = "/creators/supporting/@abc",
        )
        checkTarget(
            expected = WebDestination.External,
            path = "/@abc/plans/1",
        )
        checkTarget(
            expected = WebDestination.InApp,
            path = "/@abc/plans/1/extra",
        )
        checkTarget(
            expected = WebDestination.InApp,
            path = "/user/settings",
            host = "www.fanbox.cc.example.org",
        )
    }

    @Test
    fun sameUrlDependsOnAction() {
        for (path in listOf("/@abc", "/@abc/posts/123")) {
            checkTarget(
                expected = WebDestination.InApp,
                path = path,
            )
            checkTarget(
                expected = WebDestination.External,
                path = path,
                external = true,
            )
        }
    }

    private fun checkTarget(
        expected: WebDestination,
        scheme: String? = "Https",
        host: String? = "WWW.FANBOX.CC",
        path: String = "/",
        external: Boolean = false,
    ) {
        val actual = webDestination(
            scheme = scheme,
            host = host,
            path = path,
            forceExternal = external,
        )

        assertEquals(expected, actual)
    }
}
