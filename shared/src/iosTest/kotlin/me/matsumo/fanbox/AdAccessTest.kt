package me.matsumo.fanbox

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.matsumo.fanbox.core.model.Setting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** アプリロックが無効で設定の取得より先に解除される起動を検証する。 */
@OptIn(ExperimentalCoroutinesApi::class)
class AdAccessTest {
    private val settings = MutableSharedFlow<Setting>()
    private val events = mutableListOf<Pair<Boolean, Boolean>>()

    @Test
    fun unlockedBeforeStoredPlus() = runTest {
        verifyStartup()
    }

    private suspend fun TestScope.verifyStartup() {
        startObserver(backgroundScope)
        runCurrent()

        assertTrue(events.isEmpty())

        settings.emit(Setting.default().copy(isPlusMode = true))
        runCurrent()

        assertEquals(
            expected = listOf(true to true),
            actual = events,
        )
    }

    private fun startObserver(scope: CoroutineScope) {
        scope.launch {
            observeAdAccess(
                unlocked = MutableStateFlow(true),
                storedSetting = settings,
                update = { unlocked, privileged -> events.add(unlocked to privileged) },
            )
        }
    }
}
