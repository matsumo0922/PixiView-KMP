package me.matsumo.fanbox.core.logs.logger

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.matsumo.fanbox.core.logs.category.ScreenLog

/** 現在の画面と直近の訪問をメインスレッドで管理する。ID は比較だけに使用する。 */
class Visits {
    private var previous: String? = null
    private val current = MutableStateFlow(0L)
    val sequence = current.asStateFlow()
    private val prompts = mutableSetOf<String>()

    var route = "unknown"
        private set
    var referrer = "unknown"
        private set

    fun claimPrompt(screen: String): Boolean = route == screen && prompts.add(screen)

    fun enter(
        host: String,
        entry: String,
        screen: String,
    ): Boolean {
        val key = "$host/$entry/$screen"

        if (previous == key) return false

        previous = key
        referrer = route
        route = screen
        prompts.clear()
        current.value++

        return true
    }
}

/** 起動中の画面履歴。 */
val visits = Visits()

fun visitScreen(
    host: String,
    entry: String,
    screen: String,
) {
    if (!visits.enter(host, entry, screen)) return

    val name = screen.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase()

    ScreenLog.view(screenName = name, screenClass = screen).send()
}

/** 先読み、移動中、同じページの再描画を除外する。 */
fun shouldReportPost(
    settled: Boolean,
    last: String?,
    current: String,
): Boolean = settled && last != current

/** 予測型の戻り先が構成されても、選択確定までは訪問に含めない。 */
fun isSelectedVisit(tab: String, selected: String): Boolean = tab == selected
