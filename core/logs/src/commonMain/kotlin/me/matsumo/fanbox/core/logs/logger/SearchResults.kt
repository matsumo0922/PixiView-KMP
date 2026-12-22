package me.matsumo.fanbox.core.logs.logger

import kotlinx.coroutines.flow.MutableStateFlow
import me.matsumo.fanbox.core.logs.category.SearchLog

/** 現在の検索世代だけが最初の結果を送信できる。検索語は受け取らない。 */
class SearchResults(
    private val emit: (SearchLog) -> Unit = { it.send() },
) {
    private val pending = MutableStateFlow<Any?>(null)

    private val origins = mutableMapOf<String, String>()

    fun begin(type: String): (String) -> Unit {
        val token = Any()
        val origin = origins.getOrPut(type) { visits.searchOrigin(type) }

        pending.value = token

        return { result ->
            if (pending.compareAndSet(token, null)) {
                emit(
                    SearchLog.executed(
                        type = type,
                        result = result,
                        referrer = origin,
                    ),
                )
            }
        }
    }
}

fun discoveryResult(lists: List<Result<List<*>>>): String = when {
    lists.all { it.isFailure } -> "error"
    lists.any { it.isFailure } -> "partial"
    lists.all { it.getOrThrow().isEmpty() } -> "empty"
    else -> "ready"
}

internal fun Visits.searchOrigin(type: String): String {
    val destination = if (type == "creator_posts") "PostByCreatorSearch" else "PostSearch"

    return if (route == destination) referrer else route
}
