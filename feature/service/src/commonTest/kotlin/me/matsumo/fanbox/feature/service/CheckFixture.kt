package me.matsumo.fanbox.feature.service

import kotlinx.coroutines.CancellationException
import me.matsumo.fanbox.core.model.NewContentType
import me.matsumo.fanbox.core.model.NewPostNotificationContent
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.fanbox.Creator
import me.matsumo.fanbox.core.model.fanbox.CreatorId
import me.matsumo.fanbox.core.model.fanbox.NewsLetter
import me.matsumo.fanbox.core.model.fanbox.NewsLetterId
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.User
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** 実際の確認処理から、保存・通信・通知を呼び出した順序を記録する。 */
internal class CheckFixture :
    NewContentCheckState,
    NewContentSource,
    NewContentNotifier {
    val events = mutableListOf<String>()
    val base = Instant.parse("2026-01-01T00:00:00Z")
    val latest = base + 2.hours
    var setting = Setting.default()
    var session = true
    override var keepRecordsWithoutSession = false
    var allowed = NewContentType.entries.toSet()
    var metadata = emptyMap<String, String>()
    var record: Instant? = base
    var unauthorized = false
    var failAt: String? = null
    var cancelAt: String? = null
    var rejected = emptySet<String>()
    var isCleared = false
    var posts = listOf(
        post(
            id = "1",
            publishedAt = base + 1.hours,
        ),
        post("2", latest),
    )
    var messages = listOf(
        message(
            id = "1",
            createdAt = base + 1.hours,
        ),
        message("2", latest),
    )
    val saved = mutableMapOf<NewContentType, Instant>()
    val contents = mutableListOf<NewPostNotificationContent>()

    suspend fun run(): CheckOutcome {
        val checker = NewContentChecker(
            state = this,
            sourceProvider = {
                event("source")
                this
            },
            reportFailure = { event("failure ${it.message}") },
            clock = object : Clock {
                override fun now(): Instant {
                    event("now")

                    return latest
                }
            },
        )

        return checker.check(this) { event("interval $it") }
    }

    private fun event(name: String) {
        events.add(name)

        if (cancelAt == name) throw CancellationException(name)

        if (failAt == name) error(name)
    }

    override suspend fun generation(type: NewContentType): Int {
        event("generation $type")

        return if (type == NewContentType.POST) 7 else 9
    }

    override suspend fun loadSetting(): Setting {
        event("setting")

        return setting
    }

    override suspend fun configure(setting: Setting) = event("configure")

    override suspend fun hasSession(): Boolean {
        event("session")

        return session
    }

    override suspend fun clear(type: NewContentType) = event("clear $type")

    override suspend fun lastSeen(type: NewContentType) = record

    override suspend fun save(
        type: NewContentType,
        timestamp: Instant,
        generation: Int,
    ) {
        event("save $type $generation")

        if (!isCleared) saved[type] = timestamp
    }

    override fun logShown(type: NewContentType, count: Int) = event("log $type $count")

    override suspend fun metadata(): Map<String, String> {
        event("metadata")

        return metadata
    }

    override suspend fun posts(): List<Post> {
        event("posts")

        if (unauthorized) error("HTTP 401")

        return posts
    }

    override suspend fun messages(): List<NewsLetter> {
        event("messages")

        return messages
    }

    override suspend fun blockedCreators() = emptySet<CreatorId>()

    override suspend fun canNotify(type: NewContentType): Boolean {
        event("can $type")

        return type in allowed
    }

    override suspend fun showPost(content: NewPostNotificationContent, isSilent: Boolean): Boolean {
        contents.add(content)
        event("post ${content.postId.value} $isSilent")

        return content.postId.value !in rejected
    }

    override suspend fun showMessage(message: NewsLetter, isSilent: Boolean): Boolean {
        event("message ${message.id.value} $isSilent")

        return message.id.value !in rejected
    }

    override suspend fun showPostSummary(ids: List<PostId>) = event("summary posts ${ids.map { it.value }}")

    override suspend fun showMessageSummary(ids: List<NewsLetterId>) = event("summary messages ${ids.map { it.value }}")

    private fun post(id: String, publishedAt: Instant) = Post(
        id = PostId(id),
        title = "Title $id",
        cover = null,
        user = User(
            userId = null,
            creatorId = CreatorId("creator-$id"),
            name = "Creator $id",
            iconUrl = null,
        ),
        excerpt = "",
        feeRequired = 0,
        hasAdultContent = true,
        isLiked = false,
        isRestricted = false,
        likeCount = 0,
        commentCount = 0,
        tags = emptyList(),
        publishedDatetime = publishedAt,
        updatedDatetime = publishedAt,
    )

    private fun message(id: String, createdAt: Instant) = NewsLetter(
        id = NewsLetterId(id),
        body = "Body $id",
        createdAt = createdAt,
        creator = Creator(
            creatorId = CreatorId("creator-$id"),
            user = null,
        ),
        isRead = false,
    )
}
