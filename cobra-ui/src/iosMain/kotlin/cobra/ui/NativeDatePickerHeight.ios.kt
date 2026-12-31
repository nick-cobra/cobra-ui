package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents

internal val DatePickerHeight = 330.dp

/** The space of the grabber, the row with the title and Done, and the space below it. */
private val HeaderHeight = 76.dp

/** What a title of two lines takes on top of that, at the default text size. [BottomMargin] has room for it. */
private val SecondTitleLine = 8.dp
private val ClearActionHeight = 56.dp
private val SideMargins = 32.dp
private val BottomMargin = 16.dp

/** UIKit draws the calendar in the middle of a wider picker. */
private val WidestCalendar = 375.dp

/**
 * UIKit makes the weeks lower when there is little room, but the calendar still needs this share of its width for its
 * header and six weeks. Measured with iOS 27: 298 of 342 points, and 321 of 375.
 */
private const val LOWEST_CALENDAR_SHARE = 0.87f

/** The part of a window that decides how much height the calendar needs. [width] is without the safe areas at the sides. */
internal data class NativePickerWindow(val width: Dp, val safeBottom: Dp)

/** Every week of a month is visible, also where half height is too low for that. */
internal fun nativeDatePickerMinimum(window: NativePickerWindow, hasClearAction: Boolean): HalfHeightMinimum {
    val above = if (hasClearAction) HeaderHeight + ClearActionHeight else HeaderHeight
    val calendarWidth = (window.width - SideMargins).coerceAtMost(WidestCalendar)
    return HalfHeightMinimum(
        // A calendar that just fits may reach into the safe area.
        enough = above + SecondTitleLine + calendarWidth * LOWEST_CALENDAR_SHARE - window.safeBottom,
        height = above + DatePickerHeight + BottomMargin,
    )
}

/** The window around the call, again after every change of its size. Null while there is none. */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun currentNativePickerWindow(): NativePickerWindow? {
    // Only this tells Compose that a phone was turned or folded. The call itself can be in a smaller view.
    LocalWindowInfo.current.containerSize
    val window = LocalUIViewController.current.view.window ?: return null
    val width = window.bounds.useContents { size.width }
    return window.safeAreaInsets.useContents { NativePickerWindow((width - left - right).dp, bottom.dp) }
}
