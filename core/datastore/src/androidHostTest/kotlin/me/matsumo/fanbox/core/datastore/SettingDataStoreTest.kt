package me.matsumo.fanbox.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.matsumo.fanbox.core.model.Setting
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 保存前に両方の起動経路が空の設定を読んでも ID が分かれないことを確認する。 */
// テスト自身が実ファイルを使う DataStore の Dispatcher を提供する。
@Suppress("InjectDispatcher")
class SettingDataStoreTest : PreferenceHelper {
    @get:Rule
    val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    override fun create(name: String) = PreferenceDataStoreFactory.createWithPath(
        scope = scope,
        produceFile = { folder.root.resolve("$name.preferences_pb").absolutePath.toPath() },
    )

    override fun delete(name: String) = Unit

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun equalSnapshotsAreSilentAndFolderValuesAreMasked() {
        val before = Setting.default().copy(imageSaveDirectory = "private-one")
        val after = before.copy(imageSaveDirectory = "private-two")
        val field = Setting::imageSaveDirectory

        assertTrue(settingChange(field, before, before, "manual") == null)

        val change = checkNotNull(settingChange(field, before, after, "manual"))

        assertTrue("private" !in change.properties.toString())
        assertEquals("\"manual\"", change.properties["source"].toString())
    }

    @Test
    fun screenAndBackgroundUseTheSamePersistedId() = runBlocking {
        val store = SettingDataStore(
            preferenceHelper = this@SettingDataStoreTest,
            formatter = Json,
            ioDispatcher = Dispatchers.IO,
        )

        val initial = store.notificationSettings.first()

        checkFirstLaunch(store, initial)
    }

    private suspend fun CoroutineScope.checkFirstLaunch(store: SettingDataStore, initial: Setting) {
        val screen = async { store.withPixiViewId(initial) }
        val background = async { store.withPixiViewId(initial) }
        val id = screen.await().pixiViewId

        assertTrue(id.isNotBlank())
        assertTrue(store.loadStoredSetting().onboardingPending)
        assertTrue(store.completeOnboarding())
        assertTrue(!store.loadStoredSetting().onboardingPending)
        assertTrue(!store.completeOnboarding())
        assertEquals(
            expected = id,
            actual = background.await().pixiViewId,
        )
        assertEquals(
            expected = id,
            actual = store.loadStoredSetting().pixiViewId,
        )
    }
}
