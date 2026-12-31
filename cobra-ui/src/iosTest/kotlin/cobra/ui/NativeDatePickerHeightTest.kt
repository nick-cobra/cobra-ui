package cobra.ui

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** The heights are those that UIKit gives with iOS 27, without the safe area. A medium detent is 0.56 times a large one. */
class NativeDatePickerHeightTest {
    private class Device(val name: String, width: Int, safeBottom: Int, val largest: Double) {
        val window = NativePickerWindow(width.dp, safeBottom.dp)
        val half = largest * 0.56
    }

    private val foldedDuo = Device("iPhone Duo, folded", width = 466 - 84, safeBottom = 34, largest = 636.0)
    private val unfoldedDuo = Device("iPhone Duo, unfolded", width = 951 - 84, safeBottom = 34, largest = 627.0)
    private val iPhone18Pro = Device("iPhone 18 Pro", width = 402, safeBottom = 34, largest = 778.0)
    private val iPad = Device("iPad Pro 13-inch", width = 1032, safeBottom = 20, largest = 660.0)

    @Test
    fun theSheetKeepsHalfHeightWhereEveryWeekFits() {
        assertHeight(foldedDuo.half, foldedDuo, hasClearAction = false)
        for (hasClearAction in listOf(false, true)) assertHeight(iPhone18Pro.half, iPhone18Pro, hasClearAction)
    }

    @Test
    fun theSheetIsAsHighAsItsCalendarWhereTheLastWeekWouldBeCutOff() {
        for (device in listOf(unfoldedDuo, iPad)) assertHeight(422.0, device, hasClearAction = false)
        for (device in listOf(foldedDuo, unfoldedDuo, iPad)) assertHeight(478.0, device, hasClearAction = true)
    }

    /** Half height has room for the calendar below a title of one line here, but not below one of two. */
    @Test
    fun aTitleOfTwoLinesHasRoomToo() {
        assertHeight(422.0, Device("a window near the limit", width = 402, safeBottom = 34, largest = 657.0), hasClearAction = false)
    }

    @Test
    fun theSheetIsNeverHigherThanALargeOne() {
        val low = Device("a low window", width = 402, safeBottom = 0, largest = 400.0)
        for (hasClearAction in listOf(false, true)) assertHeight(400.0, low, hasClearAction)
    }

    private fun assertHeight(expected: Double, device: Device, hasClearAction: Boolean) = assertEquals(
        expected,
        nativeDatePickerMinimum(device.window, hasClearAction).heightFor(device.half, device.largest),
        "${device.name}, clear action: $hasClearAction",
    )
}
