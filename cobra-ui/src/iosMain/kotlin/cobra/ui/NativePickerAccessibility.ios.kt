package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import platform.UIKit.UIFont
import platform.UIKit.UIFontTextStyleBody

private const val STANDARD_MAX_BODY_SIZE = 23f
private val UIKitBodySize: () -> Float = {
    UIFont.preferredFontForTextStyle(UIFontTextStyleBody).pointSize.toFloat()
}

/** Preserve the calendar's accessibility expansion without importing a consumer typography model. */
@Composable
internal fun rememberNativePickerAccessibilityLayout(
    bodySize: () -> Float = UIKitBodySize,
    observer: IosContentSizeChangeObserver = UIKitContentSizeChangeObserver,
): Boolean {
    val fontScale = LocalDensity.current.fontScale
    val revision = remember { mutableIntStateOf(0) }
    DisposableEffect(observer) {
        val dispose = observer.observe { revision.intValue += 1 }
        onDispose(dispose)
    }
    return remember(fontScale, revision.intValue, bodySize) {
        bodySize() > STANDARD_MAX_BODY_SIZE
    }
}
