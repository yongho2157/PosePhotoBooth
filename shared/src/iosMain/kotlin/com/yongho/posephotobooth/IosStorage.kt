package com.yongho.posephotobooth

import com.yongho.posephotobooth.platform.AppStorage
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController

/**
 * Documents 폴더를 쓴다. Info.plist의 UIFileSharingEnabled, LSSupportsOpeningDocumentsInPlace를 켜 두어
 * 파일 앱의 "나의 iPad > 포즈부스"에서 로그를 꺼낼 수 있다.
 */
internal class IosStorage : AppStorage {
    var presenter: UIViewController? = null

    override val documentsDir: String =
        NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String

    override fun share(path: String) {
        var top = presenter ?: return
        while (true) top = top.presentedViewController ?: break
        val sheet = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(path)), applicationActivities = null)
        // iPad에서는 팝오버 기준 위치가 없으면 앱이 멈춘다.
        sheet.popoverPresentationController?.let { popover ->
            val view = top.view
            popover.sourceView = view
            val width = view.bounds.useContents { size.width }
            popover.sourceRect = CGRectMake(width - 60.0, 60.0, 1.0, 1.0)
        }
        top.presentViewController(sheet, animated = true, completion = null)
    }
}
