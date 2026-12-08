package me.matsumo.fanbox.core.repository.pop

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** [PopFallbackController] の抑止・スキップ・構成変更時の保持を検証するテスト。 */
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
    fun clearSuppressionReEnablesFallbackRequest() = runBlocking {
        val controller = PopFallbackController()
        controller.setUiHostForeground(true)
        controller.suppressForProcess()
        controller.clearSuppression()

        val deferred = async {
            controller.requestFallback(
                requiredError = FanboxPopError.SIGNATURE_REQUIRED,
                initialCookies = emptyList(),
            )
        }
        yield()

        val active = assertNotNull(controller.activeRequest.value)
        active.onComplete(PopFallbackSheetResult(PopFallbackReport(PopFallbackOutcome.Closed)))

        assertEquals(PopFallbackOutcome.Closed, deferred.await().report.outcome)
    }

    @Test
    fun onUiHostDisposedKeepsActiveRequestAliveForRecreation() = runBlocking {
        val controller = PopFallbackController()
        controller.setUiHostForeground(true)

        val deferred = async {
            controller.requestFallback(
                requiredError = FanboxPopError.SIGNATURE_REQUIRED,
                initialCookies = emptyList(),
            )
        }
        yield()

        controller.onUiHostDisposed()
        val retained = assertNotNull(controller.activeRequest.value)
        retained.onComplete(PopFallbackSheetResult(PopFallbackReport(PopFallbackOutcome.Returned)))

        assertEquals(PopFallbackOutcome.Returned, deferred.await().report.outcome)
    }

    @Test
    fun concurrentRequestWhileActiveReturnsSkipped() = runBlocking {
        val controller = PopFallbackController()
        controller.setUiHostForeground(true)

        val first = async {
            controller.requestFallback(
                requiredError = FanboxPopError.SIGNATURE_REQUIRED,
                initialCookies = emptyList(),
            )
        }
        yield()

        val secondResult = controller.requestFallback(
            requiredError = FanboxPopError.SIGNATURE_REQUIRED,
            initialCookies = emptyList(),
        )

        assertEquals(PopFallbackOutcome.Skipped, secondResult.report.outcome)
        assertNotNull(controller.activeRequest.value)
            .onComplete(PopFallbackSheetResult(PopFallbackReport(PopFallbackOutcome.Closed)))
        assertEquals(PopFallbackOutcome.Closed, first.await().report.outcome)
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
