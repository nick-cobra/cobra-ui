package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIDatePicker
import platform.UIKit.UIDatePickerMode
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The public picker content in a real Compose controller: the system control, and no presentation. */
@OptIn(ExperimentalForeignApi::class)
class NativePickerContentHostTest {
    private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

    private fun UIView.datePickers(): List<UIDatePicker> =
        listOfNotNull(this as? UIDatePicker) + subviews.flatMap { (it as UIView).datePickers() }

    private fun hosted(content: @Composable () -> Unit, inspect: (UIViewController) -> Unit) {
        val controller = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
            MaterialTheme { content() }
        }
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = controller
        window.hidden = false
        try {
            repeat(20) {
                window.layoutIfNeeded()
                NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
            }
            inspect(controller)
        } finally {
            window.hidden = true
            window.rootViewController = null
        }
    }

    @Test
    fun theDateContentDisplaysTheReconciledSystemCalendarAndPresentsNothing() = hosted(
        content = {
            // Saturday 15 August is refused; the earlier Friday is the nearest allowed day.
            NativeDatePickerContent(
                initial = LocalDate(2026, 8, 15), labels = labels,
                bounds = LocalDate(2026, 8, 1)..LocalDate(2026, 8, 31),
                selectable = { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY },
                onPicked = {},
            )
        },
    ) { controller ->
        val picker = controller.view.datePickers().single()
        assertEquals(UIDatePickerMode.UIDatePickerModeDate, picker.datePickerMode)
        assertEquals(LocalDate(2026, 8, 14), picker.date.toNativePickerLocalDate())
        assertEquals(LocalDate(2026, 8, 1), assertNotNull(picker.minimumDate).toNativePickerLocalDate())
        assertEquals(LocalDate(2026, 8, 31), assertNotNull(picker.maximumDate).toNativePickerLocalDate())
        assertNull(controller.presentedViewController)
    }

    @Test
    fun theTimeContentDisplaysTheSystemWheelsAndPresentsNothing() = hosted(
        content = { NativeTimePickerContent(initial = LocalTime(18, 30), labels = labels, onPicked = {}) },
    ) { controller ->
        val picker = controller.view.datePickers().single()
        assertEquals(UIDatePickerMode.UIDatePickerModeTime, picker.datePickerMode)
        assertEquals(LocalTime(18, 30), picker.date.toNativePickerLocalTime())
        assertNull(controller.presentedViewController)
    }
}
