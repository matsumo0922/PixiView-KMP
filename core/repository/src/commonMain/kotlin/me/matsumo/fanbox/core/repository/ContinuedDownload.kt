package me.matsumo.fanbox.core.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 長時間の実行を要求できないときは UIKit の猶予で継続する。 */
internal fun submitContinuation(isSupported: Boolean, submit: () -> Boolean): Boolean = isSupported && submit()

/** 受信に 90%、保存に 10% を割り当て、保存完了まで 100% を表示しない。 */
internal class DownloadProgress(
    private val onAdvance: (Int) -> Unit = {},
) {
    private val completed = MutableStateFlow(0)
    private var saved = 0

    val units = completed.asStateFlow()
    var isSuccessful = false
        private set

    fun finishEmpty() {
        isSuccessful = true
    }

    fun receiving(fraction: Float) {
        if (!fraction.isFinite()) return

        val next = (fraction.coerceIn(0f, 1f) * 900).toInt()

        completed.update { maxOf(it, next) }
        onAdvance(completed.value)
    }

    fun saved(total: Int) {
        saved++
        isSuccessful = saved == total
        completed.value = 900 + (100L * saved / total).toInt()
        onAdvance(completed.value)
    }
}
