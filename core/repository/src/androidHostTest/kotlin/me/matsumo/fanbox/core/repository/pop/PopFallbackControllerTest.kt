package me.matsumo.fanbox.core.repository.pop

import kotlinx.coroutines.runBlocking
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** [PopFallbackController] の抑止とスキップの動作を検証するテスト。 */
class PopFallbackControllerTest {

    @Test
    fun suppressedControllerReturnsSuppressedWithoutOpeningSheet() = runBlocking {
        val controller = PopFallbackController()
        controller.setUiHostForeground(true)
        controller.suppressForProcess()

        val result = controller.requestFallback(
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            initialCookies = emptyList(),
        )

        assertEquals(PopFallbackOutcome.Suppressed, result.report.outcome)
        assertNull(controller.activeRequest.value)
    }

    @Test
    fun backgroundControllerReturnsSkippedWithoutOpeningSheet() = runBlocking {
        val controller = PopFallbackController()

        val result = controller.requestFallback(
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            initialCookies = emptyList(),
        )

        assertEquals(PopFallbackOutcome.Skipped, result.report.outcome)
        assertNull(controller.activeRequest.value)
    }
}
