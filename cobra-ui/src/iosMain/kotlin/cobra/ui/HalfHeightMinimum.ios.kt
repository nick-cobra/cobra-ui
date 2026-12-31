package cobra.ui

import androidx.compose.ui.unit.Dp
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UISheetPresentationControllerDetent
import kotlin.math.min

/**
 * For content whose height is known: where half height is lower than [enough], the sheet is [height] high.
 * Both are without the safe area at the bottom, as UIKit counts the height of a sheet.
 */
internal data class HalfHeightMinimum(val enough: Dp, val height: Dp) {
    /** [half] and [largest] are what UIKit gives a sheet in the present window. */
    fun heightFor(half: Double, largest: Double): Double =
        if (half >= enough.value) half else min(height.value.toDouble(), largest)
}

/** UIKit asks for the height again when the window changes. */
@OptIn(ExperimentalForeignApi::class)
internal fun halfHeightDetent(minimum: HalfHeightMinimum): UISheetPresentationControllerDetent {
    val medium = UISheetPresentationControllerDetent.mediumDetent()
    return UISheetPresentationControllerDetent.customDetentWithIdentifier("cobra.half") { context ->
        if (context == null) return@customDetentWithIdentifier minimum.height.value.toDouble()
        minimum.heightFor(half = medium.resolvedValueInContext(context), largest = context.maximumDetentValue)
    }
}
