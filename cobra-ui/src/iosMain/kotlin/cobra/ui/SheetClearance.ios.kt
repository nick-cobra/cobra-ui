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

@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun sheetHorizontalInsets(): WindowInsets {
    val view = LocalUIViewController.current.view
    val clearance = remember(view) { mutableStateOf(view.sheetClearance()) }
    DisposableEffect(view) {
        // Observe locally even when the safe area changes without resizing the Compose root.
        val observer = object : UIView(frame = view.bounds) {
            override fun safeAreaInsetsDidChange() {
                super.safeAreaInsetsDidChange()
                clearance.value = superview?.sheetClearance()
            }

            override fun didMoveToWindow() {
                super.didMoveToWindow()
                clearance.value = superview?.sheetClearance()
            }

            override fun layoutSubviews() {
                super.layoutSubviews()
                clearance.value = superview?.sheetClearance()
            }
        }
        observer.userInteractionEnabled = false
        observer.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        view.addSubview(observer)
        onDispose { observer.removeFromSuperview() }
    }
    val local = clearance.value ?: return WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    return WindowInsets(left = local.left.dp, right = local.right.dp)
}
