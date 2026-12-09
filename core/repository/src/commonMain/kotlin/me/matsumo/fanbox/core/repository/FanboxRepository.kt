package me.matsumo.fanbox.core.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.multiplatform.webview.cookie.WebViewCookieManager
import io.github.aakira.napier.Napier
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.minus
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.plus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.matsumo.fanbox.core.common.PixiViewConfig
import me.matsumo.fanbox.core.common.util.recordException
import me.matsumo.fanbox.core.common.util.setCrashReportKey
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.datastore.BlockDataStore
import me.matsumo.fanbox.core.datastore.BookmarkDataStore
import me.matsumo.fanbox.core.datastore.OldCookieDataStore
import me.matsumo.fanbox.core.datastore.SettingDataStore
import me.matsumo.fanbox.core.datastore.cookie.MigratingFanboxCookieStorage
import me.matsumo.fanbox.core.model.FanboxErrorKind
import me.matsumo.fanbox.core.model.FanboxForbiddenReason
import me.matsumo.fanbox.core.model.GuestSource
import me.matsumo.fanbox.core.model.LoginState
import me.matsumo.fanbox.core.model.fanbox.Bell
import me.matsumo.fanbox.core.model.fanbox.Comment
import me.matsumo.fanbox.core.model.fanbox.CommentId
import me.matsumo.fanbox.core.model.fanbox.CreatorDetail
import me.matsumo.fanbox.core.model.fanbox.CreatorId
import me.matsumo.fanbox.core.model.fanbox.CreatorPlan
import me.matsumo.fanbox.core.model.fanbox.CreatorPlanDetail
import me.matsumo.fanbox.core.model.fanbox.Cursor
import me.matsumo.fanbox.core.model.fanbox.MetaData
import me.matsumo.fanbox.core.model.fanbox.NewsLetter
import me.matsumo.fanbox.core.model.fanbox.PageCursorInfo
import me.matsumo.fanbox.core.model.fanbox.PageNumberInfo
import me.matsumo.fanbox.core.model.fanbox.PageOffsetInfo
import me.matsumo.fanbox.core.model.fanbox.PaidRecord
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostDetail
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.fanbox.Tag
import me.matsumo.fanbox.core.model.fanbox.UserId
import me.matsumo.fanbox.core.model.forbiddenReasonOf
import me.matsumo.fanbox.core.model.toFanboxErrorKind
import me.matsumo.fanbox.core.model.toLoginState
import me.matsumo.fanbox.core.repository.cookie.diffFanboxCookies
import me.matsumo.fanbox.core.repository.mapper.toBell
import me.matsumo.fanbox.core.repository.mapper.toComment
import me.matsumo.fanbox.core.repository.mapper.toCreatorDetail
import me.matsumo.fanbox.core.repository.mapper.toCreatorId
import me.matsumo.fanbox.core.repository.mapper.toCreatorPlan
import me.matsumo.fanbox.core.repository.mapper.toCreatorPlanDetail
import me.matsumo.fanbox.core.repository.mapper.toCursor
import me.matsumo.fanbox.core.repository.mapper.toFanboxCommentId
import me.matsumo.fanbox.core.repository.mapper.toFanboxCreatorId
import me.matsumo.fanbox.core.repository.mapper.toFanboxCursor
import me.matsumo.fanbox.core.repository.mapper.toFanboxPost
import me.matsumo.fanbox.core.repository.mapper.toFanboxPostId
import me.matsumo.fanbox.core.repository.mapper.toFanboxUserId
import me.matsumo.fanbox.core.repository.mapper.toMetaData
import me.matsumo.fanbox.core.repository.mapper.toNewsLetter
import me.matsumo.fanbox.core.repository.mapper.toPageCursorInfo
import me.matsumo.fanbox.core.repository.mapper.toPageNumberInfo
import me.matsumo.fanbox.core.repository.mapper.toPageOffsetInfo
import me.matsumo.fanbox.core.repository.mapper.toPaidRecord
import me.matsumo.fanbox.core.repository.mapper.toPost
import me.matsumo.fanbox.core.repository.mapper.toPostDetail
import me.matsumo.fanbox.core.repository.mapper.toPostId
import me.matsumo.fanbox.core.repository.mapper.toTag
import me.matsumo.fanbox.core.repository.paging.CreatorPostsPagingSource
import me.matsumo.fanbox.core.repository.paging.HomePostsPagingSource
import me.matsumo.fanbox.core.repository.paging.SearchCreatorsPagingSource
import me.matsumo.fanbox.core.repository.paging.SearchPostsPagingSource
import me.matsumo.fanbox.core.repository.paging.SupportedPostsPagingSource
import me.matsumo.fanbox.core.repository.pop.PopAttemptHistory
import me.matsumo.fanbox.core.repository.pop.PopEventReporter
import me.matsumo.fanbox.core.repository.pop.PopFallbackReport
import me.matsumo.fanbox.core.repository.pop.minutesSinceLastPopSuccess
import me.matsumo.fanbox.core.repository.pop.popSuccessElapsedBucket
import me.matsumo.fankt.fanbox.Fanbox
import me.matsumo.fankt.fanbox.FanboxCookieRecord
import me.matsumo.fankt.fanbox.FanboxException
import me.matsumo.fankt.fanbox.FanboxListItemSchemaMismatch
import me.matsumo.fankt.fanbox.FanboxLogLevel
import me.matsumo.fankt.fanbox.InMemoryFanboxTokenStore
import me.matsumo.fankt.fanbox.pop.FanboxPopAttempt
import me.matsumo.fankt.fanbox.pop.FanboxPopError
import me.matsumo.fankt.fanbox.pop.FanboxPopKeyStore
import org.koin.core.component.KoinComponent
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

// 同じ認証セッションを使う FANBOX API の窓口として、endpoint ごとの操作を1つの契約にまとめる。
@Suppress("TooManyFunctions")
interface FanboxRepository {
    val bookmarkedPostsIds: SharedFlow<List<PostId>>
    val blockedCreators: SharedFlow<Set<CreatorId>>
    val sessionId: Flow<String?>
    val csrfToken: Flow<String?>
    val logoutTrigger: Flow<Long>
    val sessionInvalidatedTrigger: Flow<Long>

    /** FANBOX の request と response を処理している guest の出所。 */
    val guestSource: StateFlow<GuestSource>

    /**
     * クリエイターの userId ごとに、最後に分かったフォロー状態。
     *
     * FANBOX からクリエイターを取得したときと、フォロー・アンフォローしたときに更新し、[clearSession] で空にする。
     * 画面ごとに持つ [CreatorDetail.isFollowed] は取得した時点の値のため、表示にはこちらを優先する。
     */
    val followStates: StateFlow<ImmutableMap<UserId, Boolean>>

    /**
     * 配信中の guest を、CDN のキャッシュを通さずに読み込み直す。
     *
     * 配信先はその時点の developer mode で選び直す。読み込み直す前の guest で実行中の request は失敗しうる。
     */
    suspend fun reloadGuest()

    suspend fun logout()
    suspend fun clearSession()

    /** アプリの鍵ストアに PoP の鍵が保存されているかを返す。 */
    suspend fun hasPopKey(): Boolean

    /**
     * 強制 PoP ログインの 1 回限りの目印が立っているかを返す。
     *
     * 画面の回転や途中離脱では消さず、ログインを完了したときに消去する。
     */
    suspend fun isForcePopLoginPending(): Boolean

    /**
     * 強制 PoP ログインの 1 回限りの目印を保存または消去する。
     *
     * 画面の再生成で失われないよう、消去はログイン完了時のみ行う。
     */
    suspend fun setForcePopLoginPending(isPending: Boolean)

    /** 403 応答を待たずに PoP の手続きを 1 回試す。 */
    suspend fun performPop(
        endpoint: String = "login",
        timeout: Duration = 10.seconds,
    ): FanboxPopAttempt

    /** 記録済みの最新 PoP 試行連番を返す。 */
    fun latestPopAttemptSeq(): Long

    /** [afterSeq] より後に記録された [endpoint] 向けの最新の PoP 試行を返す。 */
    fun findLatestPopAttemptAfter(
        afterSeq: Long,
        endpoint: String,
    ): FanboxPopAttempt?

    /** 現在のセッションが強制 PoP ログイン済みかを返す（ループ防止用）。 */
    suspend fun isForcePopCompletedForSession(): Boolean

    /** 端末で強制 PoP 再ログインを発動した通算回数を返す。 */
    suspend fun forcePopReloginCount(): Int

    /** 強制 PoP 再ログインの通算回数を 1 増やし、更新後の回数を返す。 */
    suspend fun incrementForcePopReloginCount(): Int

    /**
     * ログイン完了時の PoP 関連状態を更新する。
     *
     * 強制 PoP の 1 回限りの目印を消去し、現在セッションのループ防止フラグと
     * 強制 PoP 再ログイン後初回 PoP 判定フラグを設定する。WebView の `/pop` で
     * 受け入れられた `verify` または `register`（HTTP 200）を観測していた場合は
     * 最後に PoP が成功した時刻も更新する。
     */
    suspend fun onLoginCompleted(
        isForcedPop: Boolean,
        isWebPopSucceeded: Boolean,
    )

    /**
     * 強制 PoP の目印を立ててセッションを破棄し、同じアカウント向けの再ログイン画面へ遷移させる。
     *
     * ブックマーク・ブロック・PoP 鍵は保持するため [logout] ではなく [clearSession] を使う。
     * 目印がすでに立っている場合や、現在のセッションが強制 pop のログインを完了済みの場合は、何もせず false を返す。
     */
    suspend fun reloginForForcePop(): Boolean

    suspend fun setSessionId(sessionId: String)

    /**
     * Room 導入より前の保存先に残っているセッションを取り込む。取り込めた場合は true を返す。
     *
     * 読み出しから取り込み元の削除までをログアウトと同じ順序制御の下で行うため、
     * 取り込みの途中でログアウトが挟まってもセッションは復活しない。
     */
    suspend fun importPreRoomSession(): Boolean

    suspend fun setCookies(cookies: List<FanboxCookieRecord>)

    /** 現在保存している Cookie の一覧を返す。PoP の予備手続き WebView へ渡すために使う。 */
    suspend fun getCookieSnapshot(): List<FanboxCookieRecord>

    /**
     * WebView の PoP 予備手続きで得た Cookie のうち、変化したものだけを保存先へ書き戻す。
     *
     * `FANBOXSESSID` が変わった場合は CSRF token も取り直す。変化があった場合は true を返す。
     */
    suspend fun applyPopFallbackCookies(webViewCookies: List<FanboxCookieRecord>): Boolean

    /** WebView の PoP 予備手続きが終了した結果を Crashlytics と Analytics へ記録する。 */
    fun reportPopFallbackCompleted(
        requiredError: FanboxPopError,
        report: PopFallbackReport,
        reloadStatus: String,
    )

    suspend fun updateCsrfToken()
    suspend fun getMetadata(): MetaData

    /**
     * 保存したセッションで FANBOX にログインしているかを確かめ、CSRF token を取り直す。
     *
     * FANBOX がセッションを無効と答えた場合だけ [LoginState.LoggedOut] を返す。メンテナンスや通信の失敗など、
     * 確かめられなかった場合は [LoginState.Unverified] を返し、保存したセッションは残す。
     */
    suspend fun checkLoginState(): LoginState

    /** ロードした guest の manifest の metadata を返す。組み込みの guest で動いているときは空の Map を返す。 */
    suspend fun getGuestMetadata(): Map<String, String>

    suspend fun getHomePosts(
        cursor: Cursor?,
        loadSize: Int = cursor?.limit ?: 10,
    ): PageCursorInfo<Post>

    /**
     * 画面を持たない処理から、ホームの投稿一覧を取得する。
     *
     * 認証切れでも [sessionInvalidatedTrigger] に通知しない。通知は画面が次に購読したときに届き、ログイン画面へ遷移させるため。
     */
    suspend fun getHomePostsInBackground(cursor: Cursor?): PageCursorInfo<Post>

    suspend fun getSupportedPosts(
        cursor: Cursor?,
        loadSize: Int = cursor?.limit ?: 10,
    ): PageCursorInfo<Post>

    suspend fun getCreatorPosts(
        creatorId: CreatorId,
        currentCursor: Cursor,
        nextCursor: Cursor?,
        loadSize: Int = currentCursor.limit ?: 10,
    ): PageCursorInfo<Post>

    suspend fun getCreatorPostsPagination(creatorId: CreatorId): List<Cursor>
    suspend fun getPostDetail(postId: PostId): PostDetail
    suspend fun getPostDetailCached(postId: PostId): PostDetail
    suspend fun getPostComment(
        postId: PostId,
        offset: Int = 0,
    ): PageOffsetInfo<Comment>

    suspend fun getPostFromQuery(
        query: String,
        creatorId: CreatorId? = null,
        page: Int = 0,
    ): PageNumberInfo<Post>

    suspend fun getCreatorFromQuery(
        query: String,
        page: Int = 0,
    ): PageNumberInfo<CreatorDetail>

    suspend fun getTagFromQuery(query: String): List<Tag>

    fun getHomePostsPager(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>>

    fun getHomePostsPagerCache(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>>

    fun getSupportedPostsPager(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>>

    fun getSupportedPostsPagerCache(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>>

    // Flow を返す前に、取得開始時点のページカーソルをサーバーから確定する。
    @Suppress("SuspendFunWithFlowReturnType")
    suspend fun getCreatorPostsPager(creatorId: CreatorId, loadSize: Int): Flow<PagingData<Post>>

    fun getCreatorPostsPagerCache(): Flow<PagingData<Post>>?
    fun getPostsFromQueryPager(
        query: String,
        creatorId: CreatorId? = null,
    ): Flow<PagingData<Post>>

    fun getPostsFromQueryPagerCache(): Flow<PagingData<Post>>?
    fun getCreatorsFromQueryPager(query: String): Flow<PagingData<CreatorDetail>>

    suspend fun getFollowingCreators(): List<CreatorDetail>
    suspend fun getFollowingPixivCreators(): List<CreatorDetail>
    suspend fun getRecommendedCreators(): List<CreatorDetail>

    suspend fun getCreatorDetail(creatorId: CreatorId): CreatorDetail
    suspend fun getCreatorDetailCached(creatorId: CreatorId): CreatorDetail
    suspend fun getCreatorTags(creatorId: CreatorId): List<Tag>

    suspend fun getSupportedPlans(): List<CreatorPlan>
    suspend fun getCreatorPlans(creatorId: CreatorId): List<CreatorPlan>
    suspend fun getCreatorPlan(creatorId: CreatorId): CreatorPlanDetail

    suspend fun getPaidRecords(): List<PaidRecord>
    suspend fun getUnpaidRecords(): List<PaidRecord>

    suspend fun getNewsLetters(): List<NewsLetter>

    /**
     * 画面を持たない処理から、メッセージ（ニュースレター）の一覧を取得する。
     *
     * 認証切れでも [sessionInvalidatedTrigger] に通知しない。通知は画面が次に購読したときに届き、ログイン画面へ遷移させるため。
     */
    suspend fun getNewsLettersInBackground(): List<NewsLetter>
    suspend fun getBells(
        page: Int = 0,
    ): PageNumberInfo<Bell>

    suspend fun likePost(postId: PostId)
    suspend fun likeComment(commentId: CommentId)

    suspend fun addComment(
        postId: PostId,
        comment: String,
        rootCommentId: CommentId? = null,
        parentCommentId: CommentId? = null,
    )

    suspend fun deleteComment(commentId: CommentId)

    suspend fun followCreator(creatorUserId: UserId)
    suspend fun unfollowCreator(creatorUserId: UserId)

    suspend fun blockCreator(creatorId: CreatorId)
    suspend fun unblockCreator(creatorId: CreatorId)

    suspend fun getBookmarkedPosts(): List<Post>
    suspend fun bookmarkPost(post: Post)
    suspend fun unbookmarkPost(post: Post)

    suspend fun setCreatorAllPostsCache(creatorId: CreatorId, posts: List<Post>)
    suspend fun getCreatorAllPostsCache(creatorId: CreatorId): List<Post>?

    /**
     * ダウンロードした内容を [onChunk] へ順に渡す。
     *
     * 各チャンクは独立した値で、次の読み出しは [onChunk] の完了を待つ。[onChunk] が投げた例外と
     * 呼び出し側のキャンセルはそのまま伝播し、いずれの場合もレスポンスは解放される。ファイルへ
     * 書き出す場合は一時的な保存先へ書き、この関数が正常に終わってから本来の位置へ移すこと。
     */
    suspend fun download(
        url: String,
        onDownload: (Float) -> Unit,
        onChunk: suspend (ByteArray) -> Unit,
    )
}

// 別々のデータ保存先と認証・通信設定を DI で受け取り、セッションを共有する。
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LongParameterList")
class FanboxRepositoryImpl(
    private val bookmarkDataStore: BookmarkDataStore,
    private val blockDataStore: BlockDataStore,
    private val userDataStore: SettingDataStore,
    private val oldCookieDataStore: OldCookieDataStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val cookieStorage: MigratingFanboxCookieStorage,
    private val guestCacheFactory: GuestCacheFactory,
    private val pixiViewConfig: PixiViewConfig,
    private val popKeyStore: FanboxPopKeyStore,
) : FanboxRepository,
    KoinComponent {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    // 記録済みの 403 の endpoint と理由。同じ障害を何度も記録しないために持つ。
    private val reportedForbidden = mutableSetOf<String>()
    private val reportedForbiddenMutex = Mutex()
    private val forcePopReloginMutex = Mutex()
    private val guestEventReporter = GuestEventReporter(scope)
    private val popEventReporter = PopEventReporter(scope)
    private val popAttemptHistory = MutableStateFlow(PopAttemptHistory())

    // guest を読み込み直すときに Fanbox を作り直しても CSRF token が失われないよう、生成した Fanbox のあいだで共有する。
    private val tokenStore = InMemoryFanboxTokenStore()

    // guest は Fanbox の生成時にロードされるため、読み込み直すときは Fanbox ごと差し替える。
    private val fanboxState = MutableStateFlow(newFanbox(loadGuestChannel(userDataStore)))
    private val fanbox: Fanbox
        get() = fanboxState.value.fanbox

    private val creatorCache = mutableMapOf<CreatorId, CreatorDetail>()
    private val _followStates = MutableStateFlow<PersistentMap<UserId, Boolean>>(persistentMapOf())
    private val followChangeMutex = Mutex()
    private val postCache = mutableMapOf<PostId, PostDetail>()
    private val creatorAllPostsCache = mutableMapOf<CreatorId, List<Post>>()
    private var homePostsPager: Flow<PagingData<Post>>? = null
    private var supportedPostsPager: Flow<PagingData<Post>>? = null
    private var creatorPostsPager: Flow<PagingData<Post>>? = null
    private var searchPostsPager: Flow<PagingData<Post>>? = null

    // ログアウトの完了を待つ呼び出し元を止めないため、受け手がいなくても送信が進む容量を持たせる。
    private val _logoutTrigger = Channel<Long>(Channel.CONFLATED)
    private val _sessionInvalidatedTrigger = Channel<Long>(Channel.CONFLATED)

    override val sessionId: Flow<String?> = fanboxState
        .flatMapLatest { it.fanbox.cookies }
        .map { list -> list.find { it.name == FANBOX_SESSION_ID_NAME }?.value }
    override val csrfToken: Flow<String?> = fanboxState.flatMapLatest { it.fanbox.csrfToken }
    override val logoutTrigger: Flow<Long> = _logoutTrigger.receiveAsFlow()
    override val sessionInvalidatedTrigger: Flow<Long> = _sessionInvalidatedTrigger.receiveAsFlow()
    override val guestSource: StateFlow<GuestSource> = guestEventReporter.source
    override val followStates: StateFlow<ImmutableMap<UserId, Boolean>> = _followStates.asStateFlow()

    override val bookmarkedPostsIds: SharedFlow<List<PostId>> = bookmarkDataStore.data
        .map { ids -> ids.map { it.toPostId() } }
        .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    override val blockedCreators: SharedFlow<Set<CreatorId>> = blockDataStore.data
        .map { ids -> ids.map { it.toCreatorId() }.toSet() }
        .shareIn(scope, SharingStarted.Eagerly, replay = 1)

    init {
        // 配信先は Fanbox の生成時に決まるため、developer mode を切り替えたら選び直した配信先から読み込み直す
        scope.launch {
            userDataStore.storedSetting
                .map { guestChannel(it.isDeveloperMode) }
                .distinctUntilChanged()
                .filter { it != fanboxState.value.channel }
                .collect { replaceFanbox(it) }
        }
    }

    override suspend fun reloadGuest() = replaceFanbox(loadGuestChannel(userDataStore))

    private suspend fun replaceFanbox(channel: GuestChannel) = withContext(ioDispatcher) {
        guestEventReporter.markLoading()

        val reloaded = newFanbox(channel = channel, bypassesCdnCache = true)
        val previous = fanboxState.getAndUpdate { reloaded }

        previous.fanbox.close()
    }

    // fankt は NONE 以外の logLevel でスキーマ不一致ごとに応答本文の断片を出力する。断片には
    // FANBOX と利用者のデータが残るため、リリースビルドでは NONE にして出力経路ごと閉じる。
    private fun newFanbox(channel: GuestChannel, bypassesCdnCache: Boolean = false) = ChanneledFanbox(
        channel = channel,
        fanbox = createFanbox(
            channel = channel,
            logLevel = if (pixiViewConfig.isDebug) FanboxLogLevel.INFO else FanboxLogLevel.NONE,
            ioDispatcher = ioDispatcher,
            cookieStorage = cookieStorage,
            tokenStore = tokenStore,
            guestCacheFactory = guestCacheFactory,
            guestEventListener = guestEventReporter::report,
            popKeyStore = popKeyStore,
            popEventListener = ::onPopAttempt,
            bypassesCdnCache = bypassesCdnCache,
        ),
    )

    override suspend fun getCookieSnapshot(): List<FanboxCookieRecord> = cookieStorage.snapshot()

    override suspend fun applyPopFallbackCookies(webViewCookies: List<FanboxCookieRecord>): Boolean {
        if (webViewCookies.isEmpty()) return false

        val initialCookies = cookieStorage.snapshot()
        val initialSessionId = initialCookies.find { it.name == FANBOX_SESSION_ID_NAME }?.value
        val changedCookies = diffFanboxCookies(initialCookies, webViewCookies)

        if (changedCookies.isEmpty()) return false

        fanbox.setCookies(changedCookies, reset = false)

        val newSessionId = changedCookies.find { it.name == FANBOX_SESSION_ID_NAME }?.value
        val isSessionChanged = newSessionId != null && newSessionId != initialSessionId
        if (isSessionChanged) {
            suspendRunCatching { fanbox.updateCsrfToken() }.onFailure { failure ->
                Napier.w(failure) { "Failed to refresh CSRF token after PoP WebView fallback." }
            }
        }

        return true
    }

    override fun reportPopFallbackCompleted(
        requiredError: FanboxPopError,
        report: PopFallbackReport,
        reloadStatus: String,
    ) {
        popEventReporter.reportFallback(
            requiredError = requiredError,
            report = report,
            reloadStatus = reloadStatus,
        )
    }

    /**
     * ログアウトする。
     *
     * 保存先から資格情報を消し終えてから完了する。以前は空の `FANBOXSESSID` を保存していたが、
     * それではセッションが残ったままになる。
     *
     * WebView の Cookie 削除に失敗しても、保存先の削除は行う。WebView 側の後始末より、
     * 資格情報を消し残さないことを優先する。
     *
     * Room 導入より前の保存先も [cookieStorage] が消す。ログアウト中の印が立っている間に
     * 消すため、途中でプロセスが終わっても取り込み元だけが残ることはない。
     *
     * 呼び出し元が取り消されても最後まで行う。途中で止まると資格情報が消し残り、
     * どこかの保存先から復活するため。
     *
     * 資格情報に加えて、ブックマークとブロックの設定と、PoP の鍵も消す。PoP の鍵はアカウントに登録されるため、
     * 別のアカウントでログインし直したときに、前のアカウントの鍵で署名しないようにする。
     * 再ログインのための [clearSession] では、同じアカウントで登録済みの鍵を使い続けるため消さない。
     */
    override suspend fun logout() = withContext(ioDispatcher + NonCancellable) {
        clearSession()

        runCatching { popKeyStore.delete() }.onFailure { failure ->
            Napier.w(failure) { "Failed to delete the FANBOX PoP key while logging out." }
        }

        bookmarkDataStore.clear()
        blockDataStore.clear()
        userDataStore.setFollowTabDefaultHome(false)

        _logoutTrigger.send(Random.nextLong())
    }

    /**
     * 資格情報と、アカウントごとに変わるフォロー状態を消す。ブックマークとブロックの設定は残す。
     *
     * ログインし直す前に古いセッションを捨てるために使う。ログインし直す利用者の多くは、起動時の確認に
     * 失敗しただけで、同じアカウントでログインし直す。そのたびに手元の設定を消さないため。
     *
     * [logout] と同じく、WebView の Cookie 削除に失敗しても保存先の削除は行い、呼び出し元が取り消されても
     * 最後まで行う。
     */
    override suspend fun clearSession() = withContext(ioDispatcher + NonCancellable) {
        runCatching {
            withContext(Dispatchers.Main) { WebViewCookieManager().removeAllCookies() }
        }.onFailure { failure ->
            Napier.w(failure) { "Failed to remove the WebView Cookies while clearing the session." }
        }

        cookieStorage.logout()

        userDataStore.setTestUser(false)
        userDataStore.setForcePopCompletedForSession(false)
        _followStates.value = persistentMapOf()
    }

    override suspend fun hasPopKey(): Boolean = withContext(ioDispatcher) {
        runCatching { popKeyStore.load() != null }.getOrDefault(false)
    }

    override suspend fun isForcePopLoginPending(): Boolean = userDataStore.isForcePopLoginPending()

    override suspend fun setForcePopLoginPending(isPending: Boolean) {
        userDataStore.setForcePopLoginPending(isPending)
    }

    @OptIn(ExperimentalTime::class)
    override suspend fun performPop(
        endpoint: String,
        timeout: Duration,
    ): FanboxPopAttempt {
        val attempt = fanbox.performPop(
            endpoint = endpoint,
            timeout = timeout,
        )

        if (attempt.isAccepted) {
            suspendRunCatching {
                userDataStore.setLastPopSuccessEpochMillis(Clock.System.now().toEpochMilliseconds())
            }
        }

        return attempt
    }

    override fun latestPopAttemptSeq(): Long = popAttemptHistory.value.lastSeq

    override fun findLatestPopAttemptAfter(
        afterSeq: Long,
        endpoint: String,
    ): FanboxPopAttempt? = popAttemptHistory.value.findLatestAfter(
        afterSeq = afterSeq,
        endpoint = endpoint,
    )

    override suspend fun isForcePopCompletedForSession(): Boolean = userDataStore.isForcePopCompletedForSession()

    override suspend fun forcePopReloginCount(): Int = userDataStore.forcePopReloginCount()

    override suspend fun incrementForcePopReloginCount(): Int = userDataStore.incrementForcePopReloginCount()

    @OptIn(ExperimentalTime::class)
    override suspend fun onLoginCompleted(
        isForcedPop: Boolean,
        isWebPopSucceeded: Boolean,
    ) = withContext(ioDispatcher + NonCancellable) {
        // 目印を消す前にループ防止の状態を保存する。間でプロセスが終わっても、ループ防止が外れないようにするため
        userDataStore.setForcePopCompletedForSession(isForcedPop)
        userDataStore.setPendingFirstPopAfterRelogin(isForcedPop)
        userDataStore.setForcePopLoginPending(false)

        if (isWebPopSucceeded) {
            userDataStore.setLastPopSuccessEpochMillis(Clock.System.now().toEpochMilliseconds())
        }
    }

    override suspend fun reloginForForcePop(): Boolean = withContext(ioDispatcher + NonCancellable) {
        forcePopReloginMutex.withLock {
            // 目印が立っていれば、別の呼び出しがすでに再ログインを始めている。
            // 強制 pop のログインを完了済みなら、遅れて届いた古い拒否である。どちらも新しいセッションを消さないよう発動しない
            val isAlreadyHandled = userDataStore.isForcePopLoginPending() || userDataStore.isForcePopCompletedForSession()
            if (isAlreadyHandled) return@withLock false

            userDataStore.setForcePopLoginPending(true)
            clearSession()
            _sessionInvalidatedTrigger.send(Random.nextLong())
            true
        }
    }

    @OptIn(ExperimentalTime::class)
    private fun onPopAttempt(attempt: FanboxPopAttempt) {
        popAttemptHistory.update { history -> history.append(attempt) }

        scope.launch {
            val nowMillis = Clock.System.now().toEpochMilliseconds()
            val lastSuccessMillis = suspendRunCatching { userDataStore.lastPopSuccessEpochMillis() }.getOrNull()
            val isForced = suspendRunCatching {
                userDataStore.consumePendingFirstPopAfterRelogin()
            }.getOrDefault(false)
            val minutes = minutesSinceLastPopSuccess(
                lastSuccessEpochMillis = lastSuccessMillis,
                nowEpochMillis = nowMillis,
            )

            if (attempt.isAccepted) {
                suspendRunCatching { userDataStore.setLastPopSuccessEpochMillis(nowMillis) }
            }

            popEventReporter.report(
                attempt = attempt,
                minutesSinceLastPopSuccess = minutes,
                elapsedType = popSuccessElapsedBucket(minutes),
                isForced = isForced,
            )
        }
    }

    override suspend fun setSessionId(sessionId: String) {
        resetUnreadableSession()
        userDataStore.setForcePopCompletedForSession(false)
        fanbox.setFanboxSessionId(sessionId)
    }

    override suspend fun importPreRoomSession(): Boolean = withContext(ioDispatcher) {
        cookieStorage.importPreRoomSession {
            oldCookieDataStore.getSessionId()?.let { sessionId ->
                // fankt の `setFanboxSessionId` が保存する形と同じにする。
                FanboxCookieRecord(
                    domain = ".fanbox.cc",
                    path = "/",
                    name = FANBOX_SESSION_ID_NAME,
                    value = sessionId,
                    expiresAtEpochMilliseconds = null,
                    secure = true,
                    hostOnly = false,
                )
            }
        }
    }

    override suspend fun setCookies(cookies: List<FanboxCookieRecord>) {
        resetUnreadableSession()
        userDataStore.setForcePopCompletedForSession(false)
        fanbox.setCookies(cookies, reset = true)
    }

    override suspend fun updateCsrfToken() {
        fanbox.updateCsrfToken()
    }

    override suspend fun getGuestMetadata(): Map<String, String> = fanbox.getGuestMetadata()

    override suspend fun checkLoginState(): LoginState {
        if (cookieStorage.isStoredSessionUnreadable()) return LoginState.SessionUnreadable
        if (sessionId.first().isNullOrBlank()) return LoginState.LoggedOut

        return suspendRunCatching { fetchLoginState() }.getOrElse { failure ->
            failure.toLoginState().also { reportUnverifiedLogin(it, failure) }
        }
    }

    // homepage の metadata は、ログインしていなくても userId が null のまま返る。ログインの判定はこの userId で行う。
    private suspend fun fetchLoginState(): LoginState {
        val metaData = getMetadata()

        if (metaData.context?.user?.userId == null) return LoginState.LoggedOut

        updateCsrfToken()

        return LoginState.LoggedIn(metaData)
    }

    /**
     * 確かめられなかった理由をクラッシュレポート基盤へ記録する。本文と認証情報は含めない。
     *
     * 通信できなかっただけの場合は記録しない。利用者の回線の状態であり、起動のたびに記録されて他の理由が埋もれるため。
     */
    private fun reportUnverifiedLogin(loginState: LoginState, failure: Throwable) {
        if (loginState !is LoginState.Unverified) return
        if (loginState.errorKind == FanboxErrorKind.Network) return

        val endpoint = (failure as? FanboxException)?.endpoint
        recordException(IllegalStateException("Login check failed. kind=${loginState.errorKind}, endpoint=$endpoint"))
    }

    /**
     * 保存したセッションが壊れていたら、保存先を初期化する。
     *
     * 壊れた状態のままでは新しいセッションを保存できない。利用者がログインし直すときは、
     * 読めない古いセッションを捨ててよいため、保存の前に初期化する。
     */
    private suspend fun resetUnreadableSession() {
        if (cookieStorage.isStoredSessionUnreadable()) cookieStorage.logout()
    }

    /**
     * fankt の list 応答でスキップされた項目をクラッシュレポート基盤へ記録する。
     *
     * [FanboxListItemSchemaMismatch] は endpoint と indexPath のみを持つため、
     * 送信内容に FANBOX や利用者のデータは含まれない。
     * ログ出力は fankt が同じ内容を Napier へ出すため行わない。
     */
    private fun recordSchemaMismatch(mismatch: FanboxListItemSchemaMismatch) {
        recordException(
            IllegalStateException(
                "FANBOX list item schema mismatch. endpoint=${mismatch.endpoint}, indexPath=${mismatch.indexPath}",
            ),
        )
    }

    /**
     * FANBOX API の認証切れを通知し、呼び出し元へ例外を再送出する。FANBOX 自身が返した 403 は理由を記録してから再送出する。
     *
     * [logout] とセッション設定系は包まない。ログアウト中の 401 で [logoutTrigger] と二重に通知したり、
     * セッションを設定する処理を認証済み API として扱ったりしないため。
     */
    private suspend fun <T> withSessionCheck(block: suspend () -> T): T = try {
        reportingForbidden(isBackground = false, block = block)
    } catch (exception: FanboxException.Unauthorized) {
        _sessionInvalidatedTrigger.send(Random.nextLong())
        throw exception
    }

    /** FANBOX 自身が返した 403 の理由を記録し、呼び出し元へ例外を再送出する。 */
    private suspend fun <T> reportingForbidden(isBackground: Boolean, block: suspend () -> T): T = try {
        block()
    } catch (exception: FanboxException.Forbidden) {
        reportFanboxForbidden(exception, isBackground)
        throw exception
    }

    /**
     * FANBOX 自身が返した 403 の理由をクラッシュレポート基盤へ記録する。
     *
     * 支援しているのに投稿を閲覧できない 403 の理由を判別できるよう、本文の `error` と遷移先の URL を記録する。
     * 値は [FanboxForbiddenReason.describe] で識別子を伏せる。本文に `error` がない 403（画像の取得など）と、
     * Cloudflare による 403 は記録しない。
     *
     * 理由は custom key にも設定し、以降に記録されるクラッシュと non-fatal に添える。Crashlytics が送信前に保持する
     * 記録の数には上限があり、画面側が記録する元の例外で詳しい記録が押し出されても、理由を失わないため。
     * PoP を求められた場合は `fanbox_pop_seen_*` も設定し、後の別種の 403 で直近の理由が上書きされても判別できるようにする。
     * 詳しい記録は endpoint・理由の区分・foreground / background の組み合わせごとに、プロセスの中で 1 回だけ残す。
     */
    private suspend fun reportFanboxForbidden(exception: FanboxException.Forbidden, isBackground: Boolean) {
        if (exception.toFanboxErrorKind() != FanboxErrorKind.Forbidden) return

        val reason = forbiddenReasonOf(exception.rawBody) ?: return
        val context = if (isBackground) "background" else "foreground"
        val description = "endpoint=${exception.endpoint}, context=$context, ${reason.describe()}"

        setCrashReportKey("fanbox_forbidden_$context", description)

        // 直近の理由は別種の 403 で上書きされるため、PoP を求められた事実はプロセスの中で保持する。
        if (reason.errorCategory().startsWith("pop_")) setCrashReportKey("fanbox_pop_seen_$context", "true")

        val key = "${exception.endpoint} ${reason.errorCategory()} $context"
        val isFirst = reportedForbiddenMutex.withLock { reportedForbidden.add(key) }

        if (isFirst) recordException(IllegalStateException("FANBOX forbidden. $description"))
    }

    override suspend fun getMetadata(): MetaData = withSessionCheck {
        fanbox.getMetadata().toMetaData()
    }

    override suspend fun getHomePosts(cursor: Cursor?, loadSize: Int): PageCursorInfo<Post> = withSessionCheck {
        fetchHomePosts(cursor)
    }

    override suspend fun getHomePostsInBackground(cursor: Cursor?): PageCursorInfo<Post> = reportingForbidden(isBackground = true) {
        fetchHomePosts(cursor)
    }

    private suspend fun fetchHomePosts(cursor: Cursor?): PageCursorInfo<Post> = fanbox
        .getHomePosts(cursor?.toFanboxCursor(), ::recordSchemaMismatch)
        .toPageCursorInfo { it.toPost() }

    override suspend fun getSupportedPosts(cursor: Cursor?, loadSize: Int): PageCursorInfo<Post> = withSessionCheck {
        fanbox.getSupportedPosts(cursor?.toFanboxCursor(), ::recordSchemaMismatch).toPageCursorInfo { it.toPost() }
    }

    override suspend fun getCreatorPosts(
        creatorId: CreatorId,
        currentCursor: Cursor,
        nextCursor: Cursor?,
        loadSize: Int,
    ): PageCursorInfo<Post> = withSessionCheck {
        fanbox.getCreatorPosts(
            creatorId = creatorId.toFanboxCreatorId(),
            cursor = currentCursor.toFanboxCursor(),
            nextCursor = nextCursor?.toFanboxCursor(),
            onItemSchemaMismatch = ::recordSchemaMismatch,
        ).toPageCursorInfo { it.toPost() }
    }

    override suspend fun getPostFromQuery(
        query: String,
        creatorId: CreatorId?,
        page: Int,
    ): PageNumberInfo<Post> = withSessionCheck {
        fanbox.getPostFromQuery(query, creatorId?.toFanboxCreatorId(), page).toPageNumberInfo { it.toPost() }
    }

    override suspend fun getCreatorPostsPagination(creatorId: CreatorId): List<Cursor> = withSessionCheck {
        fanbox.getCreatorPostsPagination(creatorId.toFanboxCreatorId()).map { it.toCursor() }
    }

    override suspend fun getCreatorFromQuery(query: String, page: Int): PageNumberInfo<CreatorDetail> = withSessionCheck {
        fanbox.searchCreators(query, page)
            .toPageNumberInfo { it.toCreatorDetail() }
            .also { recordFollowStates(it.contents) }
    }

    override suspend fun getTagFromQuery(query: String): List<Tag> = withSessionCheck {
        fanbox.searchTags(query).map { it.toTag() }
    }

    override suspend fun getPostDetail(postId: PostId): PostDetail = withSessionCheck {
        fanbox.getPostDetail(postId.toFanboxPostId()).toPostDetail()
    }

    override suspend fun getPostDetailCached(postId: PostId): PostDetail = withContext(ioDispatcher) {
        postCache.getOrPut(postId) { getPostDetail(postId) }
    }

    override suspend fun getPostComment(postId: PostId, offset: Int): PageOffsetInfo<Comment> = withSessionCheck {
        fanbox.getPostComment(
            postId = postId.toFanboxPostId(),
            offset = offset,
            onItemSchemaMismatch = ::recordSchemaMismatch,
        ).toPageOffsetInfo { it.toComment() }
    }

    override fun getHomePostsPager(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>> = Pager(
        config = PagingConfig(pageSize = loadSize),
        initialKey = null,
        pagingSourceFactory = {
            HomePostsPagingSource(this, isHideRestricted)
        },
    )
        .flow
        .cachedIn(scope)
        .also { homePostsPager = it }

    override fun getHomePostsPagerCache(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>> = homePostsPager ?: getHomePostsPager(loadSize, isHideRestricted)

    override fun getSupportedPostsPager(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>> = Pager(
        config = PagingConfig(pageSize = loadSize),
        initialKey = null,
        pagingSourceFactory = {
            SupportedPostsPagingSource(this, isHideRestricted)
        },
    )
        .flow
        .cachedIn(scope)
        .also { supportedPostsPager = it }

    override fun getSupportedPostsPagerCache(loadSize: Int, isHideRestricted: Boolean): Flow<PagingData<Post>> = supportedPostsPager ?: getSupportedPostsPager(loadSize, isHideRestricted)

    // Flow の生成に必要なカーソル一覧を先に取得し、取得失敗を呼び出し側へ返す。
    @Suppress("SuspendFunWithFlowReturnType")
    override suspend fun getCreatorPostsPager(creatorId: CreatorId, loadSize: Int): Flow<PagingData<Post>> {
        val cursors = getCreatorPostsPagination(creatorId)

        return Pager(
            config = PagingConfig(pageSize = loadSize),
            initialKey = null,
            pagingSourceFactory = {
                CreatorPostsPagingSource(
                    creatorId = creatorId,
                    cursors = cursors,
                    fanboxRepository = this,
                )
            },
        )
            .flow
            .cachedIn(scope)
            .also { creatorPostsPager = it }
    }

    override fun getCreatorPostsPagerCache(): Flow<PagingData<Post>>? = creatorPostsPager

    override fun getPostsFromQueryPager(query: String, creatorId: CreatorId?): Flow<PagingData<Post>> = Pager(
        config = PagingConfig(pageSize = 10),
        initialKey = null,
        pagingSourceFactory = {
            SearchPostsPagingSource(this, creatorId, query)
        },
    )
        .flow
        .cachedIn(scope)
        .also { searchPostsPager = it }

    override fun getPostsFromQueryPagerCache(): Flow<PagingData<Post>>? = searchPostsPager

    override fun getCreatorsFromQueryPager(query: String): Flow<PagingData<CreatorDetail>> = Pager(
        config = PagingConfig(pageSize = 10),
        initialKey = null,
        pagingSourceFactory = {
            SearchCreatorsPagingSource(this, query)
        },
    ).flow

    override suspend fun getFollowingCreators(): List<CreatorDetail> = withSessionCheck {
        fanbox.getFollowingCreators(::recordSchemaMismatch)
            .map { it.toCreatorDetail() }
            .also(::recordFollowStates)
    }

    override suspend fun getFollowingPixivCreators(): List<CreatorDetail> = withSessionCheck {
        fanbox.getFollowingPixivCreators(::recordSchemaMismatch)
            .map { it.toCreatorDetail() }
            .also(::recordFollowStates)
    }

    override suspend fun getRecommendedCreators(): List<CreatorDetail> = withSessionCheck {
        fanbox.getRecommendedCreators(::recordSchemaMismatch)
            .map { it.toCreatorDetail() }
            .also(::recordFollowStates)
    }

    override suspend fun getCreatorDetail(creatorId: CreatorId): CreatorDetail = withSessionCheck {
        fanbox.getCreatorDetail(creatorId.toFanboxCreatorId())
            .toCreatorDetail()
            .also { recordFollowStates(listOf(it)) }
    }

    override suspend fun getCreatorDetailCached(creatorId: CreatorId): CreatorDetail = withContext(ioDispatcher) {
        creatorCache.getOrPut(creatorId) { getCreatorDetail(creatorId) }
    }

    override suspend fun getCreatorTags(creatorId: CreatorId): List<Tag> = withSessionCheck {
        fanbox.getCreatorTags(creatorId.toFanboxCreatorId()).map { it.toTag() }
    }

    override suspend fun getSupportedPlans(): List<CreatorPlan> = withSessionCheck {
        fanbox.getSupportedPlans(::recordSchemaMismatch).map { it.toCreatorPlan() }
    }

    override suspend fun getCreatorPlans(creatorId: CreatorId): List<CreatorPlan> = withSessionCheck {
        fanbox.getCreatorPlans(creatorId.toFanboxCreatorId(), ::recordSchemaMismatch).map { it.toCreatorPlan() }
    }

    override suspend fun getCreatorPlan(creatorId: CreatorId): CreatorPlanDetail = withSessionCheck {
        fanbox.getCreatorPlanDetail(creatorId.toFanboxCreatorId()).toCreatorPlanDetail()
    }

    override suspend fun getPaidRecords(): List<PaidRecord> = withSessionCheck {
        fanbox.getPaidRecords().map { it.toPaidRecord() }
    }

    override suspend fun getUnpaidRecords(): List<PaidRecord> = withSessionCheck {
        fanbox.getUnpaidRecords().map { it.toPaidRecord() }
    }

    override suspend fun getNewsLetters(): List<NewsLetter> = withSessionCheck {
        fetchNewsLetters()
    }

    override suspend fun getNewsLettersInBackground(): List<NewsLetter> = reportingForbidden(isBackground = true) {
        fetchNewsLetters()
    }

    private suspend fun fetchNewsLetters(): List<NewsLetter> = fanbox.getNewsLetters().map { it.toNewsLetter() }

    override suspend fun getBells(page: Int): PageNumberInfo<Bell> = withSessionCheck {
        // 一覧を取得した時点で FANBOX 側の通知を既読にする。fankt 0.1.0 の既定は未読のまま残す
        // 挙動だが、PixiView は従来どおり既読化する。
        fanbox.getBells(
            page = page,
            onItemSchemaMismatch = ::recordSchemaMismatch,
            markNotificationsRead = true,
        ).toPageNumberInfo { it.toBell() }
    }

    override suspend fun likePost(postId: PostId) = withSessionCheck {
        fanbox.likePost(postId.toFanboxPostId())
    }

    override suspend fun likeComment(commentId: CommentId) = withSessionCheck {
        fanbox.likeComment(commentId.toFanboxCommentId())
    }

    override suspend fun addComment(
        postId: PostId,
        comment: String,
        rootCommentId: CommentId?,
        parentCommentId: CommentId?,
    ) = withSessionCheck {
        fanbox.addComment(
            postId = postId.toFanboxPostId(),
            rootCommentId = rootCommentId?.toFanboxCommentId(),
            parentCommentId = parentCommentId?.toFanboxCommentId(),
            body = comment,
        )
    }

    override suspend fun deleteComment(commentId: CommentId) = withSessionCheck {
        fanbox.deleteComment(commentId.toFanboxCommentId())
    }

    override suspend fun followCreator(creatorUserId: UserId) = changeFollowState(creatorUserId, isFollowed = true) {
        fanbox.followCreator(creatorUserId.toFanboxUserId())
    }

    override suspend fun unfollowCreator(creatorUserId: UserId) = changeFollowState(creatorUserId, isFollowed = false) {
        fanbox.unfollowCreator(creatorUserId.toFanboxUserId())
    }

    private fun recordFollowStates(creators: List<CreatorDetail>) {
        val states = creators.mapNotNull { creator -> creator.user?.userId?.let { it to creator.isFollowed } }

        _followStates.update { it + states }
    }

    private fun recordFollowState(creatorUserId: UserId, isFollowed: Boolean) {
        _followStates.update { it + (creatorUserId to isFollowed) }
    }

    // 押した直後に全画面の表示を変えるため、先に目的の状態にし、失敗したら押す前の状態に戻す。
    // 続けて押したときに、確定していない状態を「押す前の状態」として戻さないよう、変更は1つずつ行う
    private suspend fun changeFollowState(
        creatorUserId: UserId,
        isFollowed: Boolean,
        request: suspend () -> Unit,
    ) = followChangeMutex.withLock {
        val previous = _followStates.value[creatorUserId]

        recordFollowState(creatorUserId, isFollowed)

        try {
            withSessionCheck(request)
        } catch (exception: Throwable) {
            _followStates.update { states -> previous?.let { states + (creatorUserId to it) } ?: (states - creatorUserId) }
            throw exception
        }

        // 通信中に届いた取得結果が、変更前の状態で上書きしていることがあるため、成功した状態を書き直す
        recordFollowState(creatorUserId, isFollowed)
    }

    override suspend fun blockCreator(creatorId: CreatorId) {
        blockDataStore.blockCreator(creatorId.toFanboxCreatorId())
    }

    override suspend fun unblockCreator(creatorId: CreatorId) {
        blockDataStore.unblockCreator(creatorId.toFanboxCreatorId())
    }

    override suspend fun getBookmarkedPosts(): List<Post> = withContext(ioDispatcher) {
        bookmarkDataStore.get().map { it.toPost() }
    }

    override suspend fun bookmarkPost(post: Post) = withContext(ioDispatcher) {
        bookmarkDataStore.save(post.toFanboxPost())
    }

    override suspend fun unbookmarkPost(post: Post) {
        bookmarkDataStore.remove(post.toFanboxPost())
    }

    override suspend fun setCreatorAllPostsCache(creatorId: CreatorId, posts: List<Post>) {
        creatorAllPostsCache[creatorId] = posts
    }

    override suspend fun getCreatorAllPostsCache(creatorId: CreatorId): List<Post>? = creatorAllPostsCache[creatorId]

    override suspend fun download(
        url: String,
        onDownload: (Float) -> Unit,
        onChunk: suspend (ByteArray) -> Unit,
    ) = withSessionCheck {
        fanbox.download(
            url = url,
            onProgress = onDownload,
            onChunk = onChunk,
        )
    }
}

/** FANBOX のセッション Cookie の名前。 */
private const val FANBOX_SESSION_ID_NAME = "FANBOXSESSID"

/**
 * 読める状態のセッションが保存されているかを、Cookie の保存先から直接確かめる。
 *
 * [FanboxRepository] を生成しないため、guest のロードを含めて通信しない。FANBOX がそのセッションを受け付けるかは確かめない。
 */
suspend fun MigratingFanboxCookieStorage.hasStoredSession(): Boolean {
    if (isStoredSessionUnreadable()) return false

    return snapshot().any { cookie -> cookie.name == FANBOX_SESSION_ID_NAME && cookie.value.isNotBlank() }
}

/** [fanbox] と、その生成に使った guest の配信先。 */
private class ChanneledFanbox(val channel: GuestChannel, val fanbox: Fanbox)
