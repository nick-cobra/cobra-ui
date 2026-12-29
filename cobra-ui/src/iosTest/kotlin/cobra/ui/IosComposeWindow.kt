package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UIWindow

/** Compose content in a real controller and window, with a text size the test chooses. */
@OptIn(ExperimentalForeignApi::class)
internal class ComposeWindow(val window: UIWindow) {
    fun setTextSize(category: String) {
        window.traitOverrides.setPreferredContentSizeCategory(category)
        settle()
    }

    fun setWidth(width: Double, height: Double = 874.0) {
        window.setFrame(CGRectMake(0.0, 0.0, width, height))
        window.rootViewController?.view?.setFrame(window.bounds)
        settle()
    }

    fun settle() = repeat(12) {
        window.layoutIfNeeded()
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.03))
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun composeWindow(
    content: @Composable () -> Unit,
    width: Double = 402.0,
    height: Double = 874.0,
    inspect: ComposeWindow.() -> Unit,
) {
    val controller = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) { content() }
    val window = UIWindow(frame = CGRectMake(0.0, 0.0, width, height))
    window.traitOverrides.setPreferredContentSizeCategory(UIContentSizeCategoryLarge!!)
    window.rootViewController = controller
    window.hidden = false
    try {
        ComposeWindow(window).apply {
            settle()
            inspect()
        }
    } finally {
        window.hidden = true
        window.rootViewController = null
    }
}
