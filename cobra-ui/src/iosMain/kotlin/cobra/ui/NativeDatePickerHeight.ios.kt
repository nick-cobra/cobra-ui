package cobra.ui

import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import kotlin.math.min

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
 * On an iPhone UIKit makes the weeks lower when there is little room, but the calendar still needs this share of its
 * width for its header and six weeks. Measured with iOS 27: 298 of 342 points, and 321 of 375.
 */
private const val LOWEST_CALENDAR_SHARE = 0.87f

/** Every week of a month is visible, also where half height is too low for that. */
internal data class NativeDatePickerMinimum(val hasClearAction: Boolean) : HalfHeightMinimum {
    override fun heightIn(room: SheetRoom): Double {
        val above = if (hasClearAction) HeaderHeight + ClearActionHeight else HeaderHeight
        val whole = above + DatePickerHeight + BottomMargin
        val calendarWidth = (room.width - SideMargins).coerceAtMost(WidestCalendar)
        val enough = when {
            // The weeks were not lower there, and a form sheet ends above the safe area of the window.
            room.isPad -> whole
            // A calendar that just fits may reach into the safe area.
            else -> above + SecondTitleLine + calendarWidth * LOWEST_CALENDAR_SHARE - room.safeBottom
        }
        return if (room.half >= enough.value) room.half else min(whole.value.toDouble(), room.largest)
    }
}
