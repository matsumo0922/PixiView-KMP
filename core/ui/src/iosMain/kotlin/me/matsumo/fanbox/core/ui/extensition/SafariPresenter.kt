package me.matsumo.fanbox.core.ui.extensition

import kotlinx.coroutines.delay
import platform.Foundation.NSURL
import platform.SafariServices.SFSafariViewController
import platform.UIKit.UIApplication
import platform.UIKit.UINavigationController
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UITabBarController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import kotlin.time.Duration.Companion.milliseconds

/** メインスレッドで表示先を解決し、ページの読み込みとは独立に表示結果を通知する。 */
internal suspend fun presentSafari(url: NSURL, report: (Boolean) -> Unit) {
    val presenter = activePresenter() ?: return report(false)

    if (presenter is SFSafariViewController || presenter.viewIfLoaded?.window == null) return report(false)

    val safari = SFSafariViewController(url)

    // UIKit が表示を拒否すると completion が呼ばれないため、直後に表示関係も確認する。
    var reported = false

    fun finish(success: Boolean) {
        if (reported) return

        reported = true
        report(success)
    }

    presenter.presentViewController(
        viewControllerToPresent = safari,
        animated = true,
        completion = { finish(safari.viewIfLoaded?.window != null) },
    )

    if (safari.presentingViewController == null) finish(false)
}

private suspend fun activePresenter(): UIViewController? {
    // モーダルの閉じるアニメーションが終わるまで、毎回 root から表示先を確認する。
    repeat(60) {
        val root = activeWindow()?.rootViewController ?: return null

        root.visiblePresenter()?.let { return it }

        delay(16.milliseconds)
    }

    return null
}

private fun activeWindow(): UIWindow? = UIApplication.sharedApplication.connectedScenes
    .filterIsInstance<UIWindowScene>()
    .filter { scene -> scene.activationState == UISceneActivationStateForegroundActive }
    .flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }
    .singleOrNull { window -> window.isKeyWindow() }

private fun UIViewController.visiblePresenter(): UIViewController? {
    if (isBeingDismissed() || isBeingPresented()) return null
    if (this is SFSafariViewController) return this

    val child = presentedViewController ?: when (this) {
        is UINavigationController -> visibleViewController
        is UITabBarController -> selectedViewController
        else -> null
    }

    return if (child == null) this else child.visiblePresenter()
}
