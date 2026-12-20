package me.matsumo.fanbox.feature.setting.directory.items

import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.darwin.NSObject

/** 画面が所有し、選択が終わるまで UIKit の弱参照の delegate を保持する。 */
internal class FolderPicker :
    NSObject(),
    UIDocumentPickerDelegateProtocol {
    private var active: UIDocumentPickerViewController? = null
    private var selected: ((NSURL) -> Unit)? = null

    fun show(host: UIViewController, onSelected: (NSURL) -> Unit): Boolean {
        val presenter = host.viewIfLoaded?.window?.rootViewController ?: return false

        val current = active
        val isPresenting = current?.isBeingPresented() == true || current?.viewIfLoaded?.window != null

        val hasModal = current != null && presenter.presentedViewController != null

        if (isPresenting || hasModal) return true

        // delegate が呼ばれずに閉じられたピッカーは、次の提示を妨げないよう解除する。
        clear()

        val isUnavailable = presenter.isBeingDismissed() || presenter.isBeingPresented() || presenter.presentedViewController != null

        if (isUnavailable) return false

        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypeFolder),
            asCopy = false,
        )

        active = picker
        selected = onSelected
        picker.delegate = this
        picker.allowsMultipleSelection = false
        presenter.presentViewController(
            viewControllerToPresent = picker,
            animated = true,
            completion = null,
        )

        // 提示直後は host と root の presentedViewController が両方 null でも選択画面が開く。
        // 提示中は delegate を維持し、未提示や無通知で閉じた場合は次の操作時に再判定する。
        return true
    }

    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        if (controller != active) return

        val callback = selected
        val url = didPickDocumentsAtURLs.singleOrNull() as? NSURL

        clear()

        if (url != null) callback?.invoke(url)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        if (controller == active) clear()
    }

    fun clear() {
        active?.delegate = null
        active = null
        selected = null
    }
}
