package cobra.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectGetHeight
import platform.CoreGraphics.CGRectGetWidth
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth

/** UIKit clips the window safe area to this controller and includes its additional insets. */
internal data class SheetClearance(val left: Double, val right: Double)

@OptIn(ExperimentalForeignApi::class)
internal fun UIView.sheetClearance(): SheetClearance? {
    if (window == null || CGRectGetWidth(bounds) <= 0 || CGRectGetHeight(bounds) <= 0) return null
    return safeAreaInsets.useContents { SheetClearance(left, right) }
}

/** What [read] tells about the view of this Compose root, after every change of its size or safe area. */
@OptIn(ExperimentalForeignApi::class)
@Composable
private fun <T> observed(read: UIView.() -> T?): T? {
    val view = LocalUIViewController.current.view
    val measured = remember(view) { mutableStateOf(view.read()) }
    DisposableEffect(view) {
        // Observe locally even when the safe area changes without resizing the Compose root.
        val observer = object : UIView(frame = view.bounds) {
            override fun safeAreaInsetsDidChange() {
                super.safeAreaInsetsDidChange()
                measured.value = superview?.read()
            }

            override fun didMoveToWindow() {
                super.didMoveToWindow()
                measured.value = superview?.read()
            }

            override fun layoutSubviews() {
                super.layoutSubviews()
                measured.value = superview?.read()
            }
        }
        observer.userInteractionEnabled = false
        observer.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(observer)
        onDispose { observer.removeFromSuperview() }
    }
    return measured.value
}

@Composable
internal fun sheetHorizontalInsets(): WindowInsets {
    val local = observed(UIView::sheetClearance) ?: return WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    return WindowInsets(left = local.left.dp, right = local.right.dp)
}

/** The safe area above the content of a sheet, where its bar is. */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun sheetTopInsets(): WindowInsets = WindowInsets(top = (observed { safeAreaInsets.useContents { top } } ?: 0.0).dp)

/** The safe area below the content of a sheet, in points. */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun sheetBottomInset(): Double = observed { safeAreaInsets.useContents { bottom } } ?: 0.0
