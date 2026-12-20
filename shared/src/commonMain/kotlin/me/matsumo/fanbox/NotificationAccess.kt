package me.matsumo.fanbox

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.matsumo.fanbox.feature.service.NotificationOpenRequest
import me.matsumo.fanbox.feature.service.notificationPostUrl

/** メインスレッドで通知の応答と今回の復帰の認証結果を照合する。未処理の要求は最新だけを保持する。 */
internal class NotificationAccess {
    private val events = linkedSetOf<String>()
    private var pending: NotificationOpenRequest? = null
    private val ready = MutableStateFlow<NotificationOpenRequest?>(null)
    private var active = false
    private var unlocked = false

    val requests = ready.asStateFlow()

    fun accept(eventId: String, request: NotificationOpenRequest?): Boolean {
        if (!events.add(eventId)) return false

        if (events.size > 128) events.remove(events.first())

        pending = request
        publish()

        return true
    }

    fun resume() {
        active = true
        publish()
    }

    fun pause() {
        active = false
        unlocked = false
        publish()
    }

    fun unlock() {
        unlocked = true
        publish()
    }

    fun clear() {
        pending = null
        publish()
    }

    fun take(request: NotificationOpenRequest): Boolean {
        if (ready.value != request) return false

        clear()

        return true
    }

    private fun publish() {
        ready.value = pending.takeIf { active && unlocked }
    }
}

/** 通知には URL を持たせず、検証したパス要素から投稿詳細の URL を作る。 */
internal fun notificationPostRequest(creatorId: String?, postId: String): NotificationOpenRequest? {
    if (creatorId == null || !creatorId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) return null
    if (!postId.matches(Regex("[0-9]{1,32}"))) return null

    val url = notificationPostUrl(creatorId, postId) ?: return null

    return NotificationOpenRequest.PostDetail(url)
}
