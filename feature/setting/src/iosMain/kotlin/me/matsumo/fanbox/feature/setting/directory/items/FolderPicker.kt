package me.matsumo.fanbox.feature.setting.directory.items

import kotlinx.coroutines.delay
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.darwin.NSObject
import kotlin.time.Duration.Companion.seconds

/** 画面が所有し、選択が終わるまで UIKit の弱参照の delegate を保持する。 */
internal class FolderPicker :
    NSObject(),
    UIDocumentPickerDelegateProtocol {
    private var active: UIDocumentPickerViewController? = null
    private var selected: ((NSURL) -> Unit)? = null

    suspend fun show(host: UIViewController, onSelected: (NSURL) -> Unit): Boolean {
        if (active != null) return true
        if (host.viewIfLoaded?.window == null || host.presentedViewController != null) return false

        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypeFolder),
            asCopy = false,
        )

        var isPresented = false

        active = picker
        selected = onSelected
        picker.delegate = this
        picker.allowsMultipleSelection = false
        host.presentViewController(
            viewControllerToPresent = picker,
            animated = true,
            completion = { isPresented = true },
        )

        // システムのピッカーは表示中でも presentingViewController が null になるため、表示完了で判定する。
        delay(2.seconds)

        if (active != picker || isPresented) return true

        clear()

        return false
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
