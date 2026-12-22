package me.matsumo.fanbox.feature.library

import androidx.compose.animation.ContentTransform
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.ui.animation.NavigateAnimation
import me.matsumo.fanbox.core.ui.navigation.LibraryVisit
import me.matsumo.fanbox.feature.library.component.LibraryDestination
import me.matsumo.fanbox.feature.library.component.visibleIn
import me.matsumo.fanbox.feature.library.discovery.LibraryDiscoveryRoute
import me.matsumo.fanbox.feature.library.home.LibraryHomeScreen
import me.matsumo.fanbox.feature.library.message.LibraryMessageRoute
import me.matsumo.fanbox.feature.library.notify.LibraryNotifyRoute

/**
 * Library のタブの選択状態と、タブごとの画面の状態を持つ。
 *
 * 開始タブ以外を選ぶと開始タブの上に重ね、戻る操作で開始タブへ戻す。選んでいないタブの
 * rememberSaveable の状態と ViewModel も [entryDecorators] が保持し、再び選んだときに復元する。
 */
@Stable
internal class LibraryTabState(
    val startTab: LibraryDestination,
    selectedTab: MutableState<LibraryDestination>,
    private val simplified: Boolean,
    messageReloadKey: MutableIntState,
    val entryDecorators: List<NavEntryDecorator<LibraryDestination>>,
) {
    private var selectedTab by selectedTab
    val currentTab: LibraryDestination
        get() = selectedTab.visibleIn(simplified)

    /** 「メッセージ」タブの一覧を取得し直す要求の回数。通知から開くたびに増やし、「メッセージ」タブはこの値が変わったときに取得し直す。 */
    var messageReloadKey by messageReloadKey
        private set

    /** 表示するタブ。開始タブを常に先頭に置き、戻る操作の行き先にする。 */
    val visibleTabs: List<LibraryDestination>
        get() = listOf(startTab, currentTab).distinct()

    fun select(tab: LibraryDestination) {
        selectedTab = tab
    }

    fun back() {
        selectedTab = startTab
    }

    /** 「メッセージ」タブを選び、表示済みの一覧を取得し直させる。新着メッセージの通知から開いたとき、届いたメッセージを表示できるようにするため。 */
    fun openMessageTab() {
        messageReloadKey++
        select(LibraryDestination.Message)
    }
}

/**
 * 起動中の戻り先を基点として [LibraryTabState] を作る。
 *
 * 画面サイズに応じてレイアウトを切り替えてもタブの状態を失わないよう、レイアウトの分岐より上で呼ぶ。
 */
@Composable
internal fun rememberLibraryTabState(uiState: LibraryUiState): LibraryTabState {
    val startTab = if (uiState.discoveryRoot) LibraryDestination.Discovery else LibraryDestination.Home
    val selectedTab = rememberSaveable { mutableStateOf(startTab) }

    val messageReloadKey = rememberSaveable { mutableIntStateOf(0) }
    val saveableStateDecorator = rememberSaveableStateHolderNavEntryDecorator<LibraryDestination>()
    val viewModelStoreDecorator = rememberViewModelStoreNavEntryDecorator<LibraryDestination>()

    val state = remember(startTab, selectedTab, uiState.simplified, messageReloadKey, saveableStateDecorator, viewModelStoreDecorator) {
        LibraryTabState(
            startTab = startTab,
            selectedTab = selectedTab,
            simplified = uiState.simplified,
            messageReloadKey = messageReloadKey,
            entryDecorators = listOf(saveableStateDecorator, viewModelStoreDecorator),
        )
    }

    // 表示は currentTab で即座に切り替え、通常復帰時にホームへ戻らないよう選択だけを構成確定後に保存する。
    SideEffect {
        if (selectedTab.value != state.currentTab) selectedTab.value = state.currentTab
    }

    return state
}

@Composable
internal fun LibraryNavHost(
    tabState: LibraryTabState,
    openDrawer: () -> Unit,
    navigateTo: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentTab by rememberUpdatedState(tabState.currentTab)
    val currentOpenDrawer by rememberUpdatedState(openDrawer)
    val currentNavigateTo by rememberUpdatedState(navigateTo)

    // タブごとに1件だけのバックスタックを持つ。どのタブも取り除かないため、decorator の状態は破棄されない
    val entriesByTab = LibraryDestination.entries.associateWith { tab ->
        rememberDecoratedNavEntries(
            backStack = listOf(tab),
            entryDecorators = tabState.entryDecorators,
            entryProvider = { key ->
                libraryTabEntry(
                    tab = key,
                    selected = { currentTab },
                    openDrawer = { currentOpenDrawer() },
                    navigateTo = { currentNavigateTo(it) },
                    messageReloadKey = { tabState.messageReloadKey },
                )
            },
        )
    }

    NavDisplay(
        modifier = modifier,
        entries = tabState.visibleTabs.flatMap { entriesByTab.getValue(it) },
        transitionSpec = { libraryTabTransition() },
        popTransitionSpec = { libraryTabTransition() },
        predictivePopTransitionSpec = { libraryTabTransition() },
        onBack = tabState::back,
    )
}

private fun libraryTabTransition(): ContentTransform = ContentTransform(
    targetContentEnter = NavigateAnimation.Home.enter,
    initialContentExit = NavigateAnimation.Home.exit,
)

private fun libraryTabEntry(
    tab: LibraryDestination,
    selected: () -> LibraryDestination,
    openDrawer: () -> Unit,
    navigateTo: (Destination) -> Unit,
    messageReloadKey: () -> Int,
): NavEntry<LibraryDestination> = NavEntry(
    key = tab,
    contentKey = tab.name,
) {
    LibraryVisit(tab = tab.route, selected = selected().route)

    when (tab) {
        LibraryDestination.Home -> {
            LibraryHomeScreen(
                modifier = Modifier.fillMaxSize(),
                openDrawer = openDrawer,
                navigateTo = navigateTo,
            )
        }

        LibraryDestination.Discovery -> {
            LibraryDiscoveryRoute(
                modifier = Modifier.fillMaxSize(),
                openDrawer = openDrawer,
                navigateTo = navigateTo,
            )
        }

        LibraryDestination.Notify -> {
            LibraryNotifyRoute(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                openDrawer = openDrawer,
                navigateTo = navigateTo,
            )
        }

        LibraryDestination.Message -> {
            LibraryMessageRoute(
                modifier = Modifier.fillMaxSize(),
                reloadKey = messageReloadKey(),
                openDrawer = openDrawer,
                navigateTo = navigateTo,
            )
        }
    }
}
