package cobra.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIUserInterfaceIdiomPad
import platform.UIKit.UIWindow

/**
 * The room for a sheet at the moment UIKit asks for its height. [half] and [largest] are the heights that UIKit gives
 * a sheet there, without the safe area. [width] is that of the window, without the safe areas at its sides.
 */
internal data class SheetRoom(val half: Double, val largest: Double, val width: Dp, val safeBottom: Dp, val isPad: Boolean)

/** Gives a sheet of half height another height where its content does not fit. Equal ones keep the sheet as it is. */
internal fun interface HalfHeightMinimum {
    fun heightIn(room: SheetRoom): Double
}

/** UIKit asks for the height again when the window changes. [window] is read each time, so nothing has to watch it. */
@OptIn(ExperimentalForeignApi::class)
internal fun halfHeightDetent(minimum: HalfHeightMinimum, window: () -> UIWindow?): UISheetPresentationControllerDetent {
    val medium = UISheetPresentationControllerDetent.mediumDetent()
    return UISheetPresentationControllerDetent.customDetentWithIdentifier("cobra.half") { context ->
        val half = context?.let(medium::resolvedValueInContext) ?: 0.0
        val around = window()
        if (context == null || around == null) return@customDetentWithIdentifier half
        val width = around.bounds.useContents { size.width }
        around.safeAreaInsets.useContents {
            minimum.heightIn(
                SheetRoom(
                    half = half,
                    largest = context.maximumDetentValue,
                    width = (width - left - right).dp,
                    safeBottom = bottom.dp,
                    isPad = context.containerTraitCollection.userInterfaceIdiom == UIUserInterfaceIdiomPad,
                ),
            )
        }
    }
}
