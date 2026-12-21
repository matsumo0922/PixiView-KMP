package me.matsumo.fanbox.feature.library.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.DrawerState
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.model.Destination
import me.matsumo.fanbox.core.ui.extensition.LocalSnackbarHostState
import me.matsumo.fanbox.feature.library.LibraryNavHost
import me.matsumo.fanbox.feature.library.LibraryTabState
import me.matsumo.fanbox.feature.library.LibraryUiState

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LibraryMediumScreen(
    uiState: LibraryUiState,
    drawerState: DrawerState,
    snackbarHostState: SnackbarHostState,
    tabState: LibraryTabState,
    navigateTo: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        modifier = modifier,
        drawerState = drawerState,
        drawerContent = {
            LibraryDrawer(
                state = drawerState,
                setting = uiState.setting,
                simplified = uiState.simplified,
                currentDestination = tabState.currentTab,
                onClickLibrary = tabState::select,
                navigateTo = navigateTo,
            )
        },
    ) {
        Row(Modifier.fillMaxSize()) {
            if (!uiState.simplified) {
                LibraryNavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    destinations = LibraryDestination.entries.toImmutableList(),
                    currentDestination = tabState.currentTab,
                    navigateToDestination = tabState::select,
                )
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = {
                    SnackbarHost(
                        modifier = Modifier.navigationBarsPadding(),
                        hostState = snackbarHostState,
                    )
                },
            ) {
                CompositionLocalProvider(LocalSnackbarHostState provides snackbarHostState) {
                    LibraryNavHost(
                        modifier = Modifier.fillMaxSize(),
                        tabState = tabState,
                        openDrawer = {
                            scope.launch {
                                drawerState.open()
                            }
                        },
                        navigateTo = navigateTo,
                    )
                    BackHandler(drawerState.isOpen) { scope.launch { drawerState.close() } }
                }
            }
        }
    }
}
