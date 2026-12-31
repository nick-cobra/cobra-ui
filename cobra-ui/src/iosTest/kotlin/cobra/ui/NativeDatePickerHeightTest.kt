package cobra.ui

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** What UIKit gave the detent of the sheet on simulators: iOS 27.2 on the iPhones and 27.0 on the iPad. */
class NativeDatePickerHeightTest {
    private val foldedDuo = SheetRoom(half = 356.16, largest = 636.0, width = 382.dp, safeBottom = 34.dp, isPad = false)
    private val unfoldedDuo = SheetRoom(half = 351.12, largest = 627.0, width = 867.dp, safeBottom = 34.dp, isPad = false)
    private val iPhone18Pro = SheetRoom(half = 435.68, largest = 778.0, width = 402.dp, safeBottom = 34.dp, isPad = false)
    private val iPad = SheetRoom(half = 369.6, largest = 660.0, width = 1032.dp, safeBottom = 20.dp, isPad = true)

    @Test
    fun theSheetKeepsHalfHeightWhereEveryWeekFits() {
        assertHeight(356.16, foldedDuo, hasClearAction = false)
        for (hasClearAction in listOf(false, true)) assertHeight(435.68, iPhone18Pro, hasClearAction)
    }

    @Test
    fun theSheetIsAsHighAsItsCalendarWhereTheLastWeekWouldBeCutOff() {
        for (room in listOf(unfoldedDuo, iPad)) assertHeight(422.0, room, hasClearAction = false)
        for (room in listOf(foldedDuo, unfoldedDuo, iPad)) assertHeight(478.0, room, hasClearAction = true)
    }

    /** Half height has room for the calendar below a title of one line here, but not below one of two. */
    @Test
    fun aTitleOfTwoLinesHasRoomToo() {
        assertHeight(422.0, iPhone18Pro.copy(half = 368.0, largest = 657.0), hasClearAction = false)
    }

    /** The weeks do not become lower there, and the sheet does not reach into the safe area of the window. */
    @Test
    fun anIPadNeedsRoomForTheWholeCalendar() {
        assertHeight(422.0, iPad.copy(half = 421.0, largest = 752.0), hasClearAction = false)
        assertHeight(422.5, iPad.copy(half = 422.5, largest = 754.0), hasClearAction = false)
    }

    @Test
    fun theSheetIsNeverHigherThanALargeOne() {
        val low = iPhone18Pro.copy(half = 224.0, largest = 400.0)
        for (hasClearAction in listOf(false, true)) assertHeight(400.0, low, hasClearAction)
    }

    private fun assertHeight(expected: Double, room: SheetRoom, hasClearAction: Boolean) =
        assertEquals(expected, NativeDatePickerMinimum(hasClearAction).heightIn(room), "$room, clear action: $hasClearAction")
}
