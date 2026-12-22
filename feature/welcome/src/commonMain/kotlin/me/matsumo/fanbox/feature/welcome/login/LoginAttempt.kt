package me.matsumo.fanbox.feature.welcome.login

import me.matsumo.fanbox.core.logs.category.WelcomeLog
import me.matsumo.fanbox.core.logs.logger.send

/** 入力の確定または Web entry に対応する試行。終了後の callback は無視する。 */
internal class LoginAttempt(
    private val method: String,
    private val forced: Boolean,
    private val emit: (WelcomeLog) -> Unit = { it.send() },
) {
    private var finished = false

    init {
        emit(WelcomeLog.loginStarted(method, forced))
    }

    fun finish(result: String) {
        if (finished) return

        finished = true
        emit(
            WelcomeLog.loginFinished(
                method = method,
                isForced = forced,
                result = result,
            ),
        )
    }
}
