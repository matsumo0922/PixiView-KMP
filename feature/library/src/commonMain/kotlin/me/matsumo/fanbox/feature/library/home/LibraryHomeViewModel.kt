package me.matsumo.fanbox.feature.library.home

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.matsumo.fanbox.core.billing.BillingClient
import me.matsumo.fanbox.core.common.util.suspendRunCatching
import me.matsumo.fanbox.core.datastore.OfferBannerDataStore
import me.matsumo.fanbox.core.logs.category.OffersLog
import me.matsumo.fanbox.core.logs.logger.send
import me.matsumo.fanbox.core.model.BillingPlan
import me.matsumo.fanbox.core.model.Destination.PostDetail.PagingType
import me.matsumo.fanbox.core.model.OfferBanner
import me.matsumo.fanbox.core.model.Setting
import me.matsumo.fanbox.core.model.fanbox.Post
import me.matsumo.fanbox.core.model.fanbox.PostId
import me.matsumo.fanbox.core.model.resolveOfferBanner
import me.matsumo.fanbox.core.model.resolveOfferCycle
import me.matsumo.fanbox.core.repository.FanboxRepository
import me.matsumo.fanbox.core.repository.SettingRepository
import me.matsumo.fanbox.core.ui.extensition.Platform
import me.matsumo.fanbox.core.ui.extensition.currentPlatform
import me.matsumo.fanbox.core.ui.navigation.PostList
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

class LibraryHomeViewModel(
    private val settingRepository: SettingRepository,
    private val fanboxRepository: FanboxRepository,
    private val billingClient: BillingClient,
    private val offerBannerDataStore: OfferBannerDataStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LibraryUiState(
            setting = Setting.default(),
            bookmarkedPostsIds = emptyList(),
            homePaging = PostList.create(this, PagingType.Home),
            supportedPaging = PostList.create(this, PagingType.Supported),
        ),
    )

    val uiState = _uiState.asStateFlow()
    val updatePlusTrigger = settingRepository.updatePlusMode

    /** 表示のログを送ったバナー。オファーの種類と周期の組ごとに、表示のログを 1 回だけ送るため。 */
    private val shownOfferBanners = mutableSetOf<Pair<String, Int>>()

    /** オファーの判定に使うプラン。取得に失敗した場合は、前回に取得したプランのままにする。 */
    private val offerPlans = MutableStateFlow(emptyList<BillingPlan>())

    /**
     * ホームの投稿一覧の最上部に表示するオファーのバナー。表示しない場合は null。
     *
     * 購読が始まるたびに、プランを裏で取得し直す。取得に失敗しても、ホームを再び表示したときやアプリに戻ったときに回復できるようにするため。
     * 取得を待たずに、前回のプランと現在の時刻・設定・閉じた周期から判定し直すため、購読の再開時に古いバナーが残らない。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val offerBanner = offerPlans
        .flatMapLatest { plans -> offerBannerFlow(plans) }
        .onStart { refreshOfferPlans() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(stopTimeout = 5.seconds),
            initialValue = null,
        )

    init {
        viewModelScope.launch {
            settingRepository.setting.collectLatest { userData ->
                val loadSize = if (userData.isHideRestricted || userData.isUseGridMode) 20 else 10
                val isHideRestricted = userData.isHideRestricted

                _uiState.value = uiState.value.copy(
                    setting = userData,
                    homePaging = PostList.create(
                        owner = this@LibraryHomeViewModel,
                        type = PagingType.Home,
                        source = fanboxRepository.getHomePostsPager(loadSize, isHideRestricted),
                    ),
                    supportedPaging = PostList.create(
                        owner = this@LibraryHomeViewModel,
                        type = PagingType.Supported,
                        source = fanboxRepository.getSupportedPostsPager(loadSize, isHideRestricted),
                    ),
                )
            }
        }

        viewModelScope.launch {
            fanboxRepository.bookmarkedPostsIds.collectLatest {
                _uiState.value = uiState.value.copy(bookmarkedPostsIds = it)
            }
        }
    }

    /** オファーの判定に使うプランを取得し直す。Android だけで表示し、iOS ではプランを取得しない。 */
    private fun refreshOfferPlans() {
        if (currentPlatform != Platform.Android) return

        viewModelScope.launch {
            val plans = suspendRunCatching { billingClient.getPlans() }.getOrNull() ?: return@launch
            offerPlans.value = plans.plans
        }
    }

    private fun offerBannerFlow(plans: List<BillingPlan>): Flow<OfferBanner?> = combine(
        settingRepository.setting,
        offerBannerDataStore.dismissedCycleNumber,
        currentEpochSecondsFlow(plans),
    ) { setting, dismissedCycleNumber, currentEpochSeconds ->
        resolveOfferBanner(
            hasPrivilege = setting.hasPrivilege,
            plans = plans,
            offerCycle = resolveOfferCycle(setting.firstLaunchTime, currentEpochSeconds),
            dismissedCycleNumber = dismissedCycleNumber,
        )
    }

    /**
     * 現在の時刻（epoch 秒）を流す。
     *
     * オファーがある間は、提示の残り時間と周期の切り替わりをバナーに反映できるよう、1 秒ごとに流す。購読が止まると更新も止まる。
     */
    private fun currentEpochSecondsFlow(plans: List<BillingPlan>): Flow<Long> = flow {
        val hasOffer = plans.any { plan -> plan.trialPeriod != null || plan.introOffer != null }

        emit(nowEpochSeconds())

        while (hasOffer) {
            delay(1.seconds)
            emit(nowEpochSeconds())
        }
    }

    fun onOfferBannerShown(banner: OfferBanner) {
        val isFirstShown = shownOfferBanners.add(banner.logValue to banner.cycleNumber)
        if (!isFirstShown) return

        OffersLog.bannerShown(banner.logValue, banner.cycleNumber).send()
    }

    fun onOfferBannerTapped(banner: OfferBanner) {
        OffersLog.bannerTapped(banner.logValue, banner.cycleNumber).send()
    }

    fun onOfferBannerDismissed(banner: OfferBanner) {
        OffersLog.bannerDismissed(banner.logValue, banner.cycleNumber).send()

        viewModelScope.launch {
            offerBannerDataStore.setDismissedCycleNumber(banner.cycleNumber)
        }
    }

    fun postLike(postId: PostId) {
        viewModelScope.launch {
            suspendRunCatching {
                fanboxRepository.likePost(postId)
            }
        }
    }

    fun postBookmark(post: Post, isBookmarked: Boolean) {
        viewModelScope.launch {
            suspendRunCatching {
                if (isBookmarked) {
                    fanboxRepository.bookmarkPost(post)
                } else {
                    fanboxRepository.unbookmarkPost(post)
                }
            }
        }
    }
}

@Stable
data class LibraryUiState(
    val setting: Setting,
    val bookmarkedPostsIds: List<PostId>,
    val homePaging: PostList,
    val supportedPaging: PostList,
)

@OptIn(ExperimentalTime::class)
private fun nowEpochSeconds(): Long = Clock.System.now().epochSeconds
