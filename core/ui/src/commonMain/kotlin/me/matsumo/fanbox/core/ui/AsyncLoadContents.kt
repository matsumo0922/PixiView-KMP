package me.matsumo.fanbox.core.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.matsumo.fanbox.core.model.ScreenState
import me.matsumo.fanbox.core.ui.extensition.LocalSnackbarHostState
import me.matsumo.fanbox.core.ui.navigation.TrackError
import me.matsumo.fanbox.core.ui.view.ErrorView
import me.matsumo.fanbox.core.ui.view.LoadingView

// 既定では同じ Modifier を内側にも適用する既存レイアウトを維持する。解消: https://github.com/matsumo0922/PixiView-KMP/issues/165
@Suppress("ModifierReused")
@Composable
fun <T> AsyncLoadContents(
    screenState: ScreenState<T>,
    modifier: Modifier = Modifier,
    otherModifier: Modifier = modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    cornerShape: RoundedCornerShape = RoundedCornerShape(0.dp),
    retryAction: (() -> Unit)? = null,
    terminate: (() -> Unit)? = null,
    loadingMessage: String? = null,
    loadingMessageColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable (T) -> Unit,
) {
    var retry by rememberSaveable { mutableStateOf(false) }

    if (screenState is ScreenState.Idle && retry) SideEffect { retry = false }

    Scaffold(
        modifier = modifier,
        snackbarHost = {
            SnackbarHost(
                modifier = Modifier.navigationBarsPadding(),
                hostState = LocalSnackbarHostState.current,
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { _ ->
        AnimatedContent(
            modifier = Modifier
                .clip(cornerShape)
                .background(containerColor),
            targetState = screenState,
            transitionSpec = { fadeIn().togetherWith(fadeOut()) },
            contentKey = { it::class.simpleName },
            label = "AsyncLoadContents",
        ) { state ->
            when (state) {
                is ScreenState.Idle -> {
                    content.invoke(state.data)
                }

                is ScreenState.Loading -> {
                    LoadingView(
                        modifier = otherModifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.2f)),
                        message = loadingMessage,
                        messageColor = loadingMessageColor,
                    )
                }

                is ScreenState.Error -> {
                    if (screenState === state) TrackError(state, retry)

                    ErrorView(
                        modifier = otherModifier.fillMaxWidth(),
                        errorState = state,
                        retryAction = retryAction?.let { action ->
                            {
                                retry = true
                                action()
                            }
                        },
                        terminate = terminate,
                    )
                }
            }
        }
    }
}
