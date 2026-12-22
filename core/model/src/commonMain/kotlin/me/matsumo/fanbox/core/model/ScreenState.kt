package me.matsumo.fanbox.core.model

import androidx.compose.runtime.Stable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.jetbrains.compose.resources.StringResource

@Stable
sealed interface ScreenState<out T> {
    data object Loading : ScreenState<Nothing>

    data class Error(
        val message: StringResource,
        val retryTitle: StringResource? = null,
        val title: StringResource? = null,
        val kind: String = "unknown",
        val popRequired: String? = null,
    ) : ScreenState<Nothing> {
        /** 同じエラー世代を一度だけ報告する印。copy() で生成したインスタンスは別世代として扱う。 */
        var reported = false
            private set

        fun claim(): Boolean {
            if (reported) return false

            reported = true

            return true
        }
    }

    data class Idle<T>(var data: T) : ScreenState<T>
}

@Stable
sealed interface TranslationState<out T> {
    data object Loading : TranslationState<Nothing>
    data object None : TranslationState<Nothing>

    data class Translated<T>(val data: T) : TranslationState<T>
}

fun <T> ScreenState<T>.updateWhenIdle(action: (T) -> T): ScreenState<T> = if (this is ScreenState.Idle) {
    val newData = action(data)
    ScreenState.Idle(newData)
} else {
    this
}

fun <T> MutableStateFlow<ScreenState<T>>.updateWhenIdle(action: (T) -> T) {
    update { this.value.updateWhenIdle(action) }
}
