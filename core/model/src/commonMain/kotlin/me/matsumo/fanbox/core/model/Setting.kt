package me.matsumo.fanbox.core.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.intl.Locale
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime

/** アプリ全体のユーザー設定を表すモデル。 */
@Immutable
@Serializable
data class Setting(
    val pixiViewId: String,
    val themeConfig: ThemeConfig,
    val themeColorConfig: ThemeColorConfig,
    val translateLanguage: String,
    val downloadFileType: DownloadFileType,
    val imageSaveDirectory: String,
    val fileSaveDirectory: String,
    val postSaveDirectory: String,
    val firstLaunchTime: Long,
    val isAgreedPrivacyPolicy: Boolean,
    val isAgreedTermsOfService: Boolean,
    val isUseAppLock: Boolean,
    val isUseDynamicColor: Boolean,
    val isUseGridMode: Boolean,
    val isUseInfinityPostDetail: Boolean,
    val isDefaultFollowTabInHome: Boolean,
    val isHideAdultContents: Boolean,
    val isOverrideAdultContents: Boolean,
    val isHideRestricted: Boolean,
    val isAutoImagePreview: Boolean,
    val isNewPostNotificationEnabled: Boolean,
    val isNewMessageNotificationEnabled: Boolean,
    val isHideAdultContentsInNotification: Boolean,
    val isTestUser: Boolean,
    val isDeveloperMode: Boolean,
    val isPlusMode: Boolean,
    val isPlusTrial: Boolean,
    val isPlusSubscriptionSetToCancel: Boolean,
    val plusUnsubscribeDetectedAtMillis: Long?,
    val plusPlanType: BillingPlan.Type,
    val plusRetentionPromptLastShownAtMillis: Long,
    val plusRetentionPromptLastShownUnsubscribeDetectedAtMillis: Long?,
    val onboardingPending: Boolean = false,
) {
    /** Plus として扱う機能を利用できるかどうか。 */
    val hasPrivilege get() = isPlusMode || isDeveloperMode

    /** 課金画面で契約中として扱うプラン。Plus が有効で、契約プランが分かる場合だけ返す。 */
    val subscribedPlanType get() = plusPlanType.takeIf { planType -> isPlusMode && planType != BillingPlan.Type.UNKNOWN }

    /** クリエイター全投稿の一括ダウンロードを利用できるかどうか。 */
    val canBulkDownload get() = isDeveloperMode || (isPlusMode && !isPlusTrial)

    /** 成人向けコンテンツを表示できるかどうか。 */
    val isAllowedShowAdultContents get() = !isTestUser && isOverrideAdultContents

    /** インタースティシャル広告を表示する期間に入っているかどうか。 */
    @OptIn(ExperimentalTime::class)
    val shouldShowInterstitialAd get() = (Clock.System.now().epochSeconds - firstLaunchTime) > 2.days.inWholeSeconds

    /** 解約予約中の Plus ユーザーとして扱うかどうか。 */
    val isSubscriptionSetToCancel get() = isPlusMode && isPlusSubscriptionSetToCancel

    /** リテンション UI で年額プランへの訴求を表示するかどうか。 */
    val shouldShowBillingRetentionAnnualOffer get() = plusPlanType != BillingPlan.Type.ANNUAL

    /** プロセス内のリテンション UI 二重表示を防ぐための表示履歴キー。 */
    val billingRetentionPromptDedupeKey
        get() = "${plusUnsubscribeDetectedAtMillis ?: "unknown"}:$plusRetentionPromptLastShownAtMillis"

    /** 初回起動から指定時刻までの経過日数（切り捨て）。初回起動の日時が未記録なら -1 を返す。 */
    fun daysSinceFirstLaunch(currentEpochSeconds: Long): Int {
        if (firstLaunchTime < 0L) return -1

        val elapsedSeconds = (currentEpochSeconds - firstLaunchTime).coerceAtLeast(0L)

        return (elapsedSeconds / 1.days.inWholeSeconds).toInt()
    }

    /** 指定時刻でリテンション UI を表示できるかどうか。 */
    fun canShowBillingRetentionPrompt(currentTimeMillis: Long): Boolean {
        if (!isSubscriptionSetToCancel) return false

        val hasNeverShown = plusRetentionPromptLastShownAtMillis < 0L
        if (hasNeverShown) return true

        val isNewEpisode = plusRetentionPromptLastShownUnsubscribeDetectedAtMillis != plusUnsubscribeDetectedAtMillis
        if (isNewEpisode) return true

        val elapsedTimeMillis = currentTimeMillis - plusRetentionPromptLastShownAtMillis
        val hasClockMovedBackwards = elapsedTimeMillis < 0L
        if (hasClockMovedBackwards) return true

        return elapsedTimeMillis >= 1.days.inWholeMilliseconds
    }

    /** アプリ設定の初期値を生成するオブジェクト。 */
    companion object Companion {
        @OptIn(ExperimentalTime::class)
        fun default(): Setting = Setting(
            pixiViewId = "",
            themeConfig = ThemeConfig.System,
            themeColorConfig = ThemeColorConfig.Blue,
            translateLanguage = Locale.current.language,
            downloadFileType = DownloadFileType.ORIGINAL,
            imageSaveDirectory = "",
            fileSaveDirectory = "",
            postSaveDirectory = "",
            firstLaunchTime = -1L,
            isAgreedPrivacyPolicy = false,
            isAgreedTermsOfService = false,
            isUseAppLock = false,
            isUseDynamicColor = false,
            isUseGridMode = false,
            isUseInfinityPostDetail = false,
            isDefaultFollowTabInHome = false,
            isHideAdultContents = true,
            isOverrideAdultContents = true,
            isHideRestricted = false,
            isAutoImagePreview = false,
            isNewPostNotificationEnabled = true,
            isNewMessageNotificationEnabled = true,
            isHideAdultContentsInNotification = false,
            isTestUser = false,
            isDeveloperMode = false,
            isPlusMode = false,
            isPlusTrial = false,
            isPlusSubscriptionSetToCancel = false,
            plusUnsubscribeDetectedAtMillis = null,
            plusPlanType = BillingPlan.Type.UNKNOWN,
            plusRetentionPromptLastShownAtMillis = -1L,
            plusRetentionPromptLastShownUnsubscribeDetectedAtMillis = null,
        )
    }
}
