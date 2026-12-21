package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.LocalDate
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIAccessibilityTraitNotEnabled
import platform.UIKit.UIDatePicker
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityActivate
import platform.UIKit.accessibilityElements
import platform.UIKit.accessibilityLabel
import platform.UIKit.accessibilityTraits
import platform.darwin.NSObject

private fun day(dayOfMonth: Int) = LocalDate(2026, 9, dayOfMonth)

/**
 * A date picker's limits and rule can change while it is open. Every case here has a twin with the same name in
 * `NativeDatePickerChangingLimitsCases` for Android, so the two platforms keep the same rules.
 */
@OptIn(ExperimentalForeignApi::class)
class NativeDatePickerChangingLimitsTest {
    private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")
    private var shown by mutableStateOf(true)
    private val initial = day(18)
    private var bounds by mutableStateOf(day(1)..day(20))
    private var selectable by mutableStateOf<(LocalDate) -> Boolean>({ true })
    private var clearLabel by mutableStateOf<String?>(null)
    private var cleared = 0
    private val picked = mutableListOf<LocalDate>()

    @Test
    fun widerLimitsKeepTheSelectedDay() = picking { view ->
        change { bounds = day(1)..day(30) }

        assertEquals(day(18), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(18)), picked)
    }

    @Test
    fun aDayThatWiderLimitsAllowCanBeChosen() = picking { view ->
        assertEquals(day(20), view.picker().dayOf(view.picker().maximumDate))
        change { bounds = day(1)..day(30) }

        assertEquals(day(30), view.picker().dayOf(view.picker().maximumDate))
        view.choose(day(25))
        view.confirm()
        assertEquals(listOf(day(25)), picked)
    }

    @Test
    fun anEarlierLastDayMovesTheSelectionToIt() = picking { view ->
        change { bounds = day(1)..day(10) }

        assertEquals(day(10), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    /** The case of a first day that is always today, with today selected when midnight passes. */
    @Test
    fun aLaterFirstDayMovesTheSelectionToIt() = picking { view ->
        change { bounds = day(19)..day(20) }

        assertEquals(day(19), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(19)), picked)
    }

    @Test
    fun aSelectionMovedToAnotherMonthIsShown() = picking { view ->
        change { bounds = LocalDate(2026, 7, 1)..LocalDate(2026, 7, 31) }

        assertEquals(LocalDate(2026, 7, 31), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(LocalDate(2026, 7, 31)), picked)
    }

    @Test
    fun aChoiceTheNewLimitsStillAllowIsKept() = picking { view ->
        view.choose(day(5))
        change { bounds = day(1)..day(10) }

        assertEquals(day(5), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(5)), picked)
    }

    @Test
    fun aDayOutsideTheNewLimitsCannotBeChosen() = picking { view ->
        change { bounds = day(1)..day(10) }

        assertEquals(day(10), view.picker().dayOf(view.picker().maximumDate))
        view.choose(day(15))
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    @Test
    fun aDayANewRuleRefusesIsNeverReturned() = picking { view ->
        change { selectable = { it != day(18) } }

        view.assertDoneDisabled()
        view.pressDone()
        assertEquals(emptyList(), picked)

        view.choose(day(17))
        view.confirm()
        assertEquals(listOf(day(17)), picked)
    }

    @Test
    fun aDayTheSameRuleNowRefusesIsNeverReturned() {
        var refused by mutableStateOf<LocalDate?>(null)
        picking { view ->
            change { selectable = { it != refused } }
            view.assertDoneEnabled()
            change { refused = day(18) }

            view.assertDoneDisabled()
            view.pressDone()
            assertEquals(emptyList(), picked)
        }
    }

    /** The rule reads a plain variable, so nothing tells the open picker that its answer changed. */
    @Test
    fun aDayRefusedWithoutNoticeIsNeverReturned() {
        var refused: LocalDate? = null
        picking { view ->
            change { selectable = { it != refused } }
            view.assertDoneEnabled()
            refused = day(18)

            view.pressDone()
            assertEquals(emptyList(), picked)
        }
    }

    @Test
    fun aDayTheSameRuleStartsToAllowCanBeChosen() {
        var last by mutableStateOf(day(18))
        picking { view ->
            change { selectable = { it <= last } }
            change { last = day(20) }

            view.choose(day(19))
            view.confirm()
            assertEquals(listOf(day(19)), picked)
        }
    }

    /** UIKit cannot grey out a single day, so the tap is accepted and Done is disabled. */
    @Test
    fun aDayTheSameRuleNowRefusesCannotBeChosen() {
        var last by mutableStateOf(day(20))
        picking { view ->
            change { selectable = { it <= last } }
            change { last = day(18) }

            view.choose(day(19))
            view.assertDoneDisabled()
            view.pressDone()
            assertEquals(emptyList(), picked)
        }
    }

    @Test
    fun aSelectionThatIsAllowedAgainCanBeConfirmed() {
        var refused by mutableStateOf<LocalDate?>(null)
        picking { view ->
            change { selectable = { it != refused } }
            change { refused = day(18) }
            view.assertDoneDisabled()
            change { selectable = { true } }
            view.assertDoneEnabled()

            change { selectable = { it != day(18) } }
            view.assertDoneDisabled()
            change { selectable = { true } }

            assertEquals(day(18), view.picker().shownDay())
            view.confirm()
            assertEquals(listOf(day(18)), picked)
        }
    }

    @Test
    fun aSelectionMovesToALimitThatTheRuleRefuses() = picking { view ->
        change {
            selectable = { it != day(10) }
            bounds = day(1)..day(10)
        }
        assertEquals(day(10), view.picker().shownDay())
        view.assertDoneDisabled()
        change { selectable = { true } }

        assertEquals(day(10), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    /** Android greys a refused day out, so only iOS can select one. */
    @Test
    fun aRefusedDayThatWasTappedCanBeConfirmedOnceAllowed() {
        var refused by mutableStateOf<LocalDate?>(day(12))
        picking { view ->
            change { selectable = { it != refused } }
            view.choose(day(12))
            view.assertDoneDisabled()
            change { refused = null }

            assertEquals(day(12), view.picker().shownDay())
            view.confirm()
            assertEquals(listOf(day(12)), picked)
        }
    }

    @Test
    fun severalChangesInARowEachApply() = picking { view ->
        change { bounds = day(1)..day(10) }
        assertEquals(day(10), view.picker().shownDay())
        change { bounds = day(1)..day(30) }
        assertEquals(day(10), view.picker().shownDay())
        change { bounds = day(12)..day(30) }
        assertEquals(day(12), view.picker().shownDay())
        assertEquals(day(12), view.picker().dayOf(view.picker().minimumDate))
        change { bounds = day(12)..day(28) }

        view.choose(day(28))
        view.confirm()
        assertEquals(listOf(day(28)), picked)
    }

    @Test
    fun reopeningOnAnExpiredInitialDayMovesToTheNearestAllowedDay() = picking { view ->
        change { shown = false }
        change { bounds = day(1)..day(10) }
        change { shown = true }

        assertEquals(day(10), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    /** iOS starts again from the initial day; Android restores the choice made before the picker closed. */
    @Test
    fun reopeningAfterTheChosenDayExpiredNeverReturnsIt() = picking { view ->
        view.choose(day(5))
        change { shown = false }
        change { bounds = day(8)..day(20) }
        change { shown = true }

        assertEquals(day(18), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(18)), picked)
    }

    @Test
    fun aClearActionThatArrivesAndLeavesKeepsTheChoice() = picking { view ->
        view.choose(day(5))
        change { clearLabel = "Clear" }
        assertNotNull(view.element("Clear"))
        change { clearLabel = null }

        assertNull(view.element("Clear"))
        assertEquals(day(5), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(5)), picked)
        assertEquals(0, cleared)
    }

    private fun picking(test: (UIView) -> Unit) {
        val controller = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
            MaterialTheme {
                if (shown) {
                    NativeDatePickerContent(
                        initial = initial, labels = labels, bounds = bounds, selectable = selectable,
                        clearActionLabel = clearLabel, onClear = clearLabel?.let { { cleared++ } },
                        onPicked = { picked += it },
                    )
                }
            }
        }
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = controller
        window.hidden = false
        try {
            repeat(40) {
                if (controller.view.pickers().isEmpty()) {
                    window.layoutIfNeeded()
                    settle()
                }
            }
            settle()
            assertEquals(day(18), controller.view.picker().shownDay())
            test(controller.view)
        } finally {
            window.hidden = true
            window.rootViewController = null
        }
    }

    private fun change(change: () -> Unit) {
        change()
        settle()
    }

    /** Sets a day as UIKit does for a tap, and runs the registered action; this process has no UIApplication. */
    private fun UIView.choose(day: LocalDate) {
        val picker = picker()
        val components = NSDateComponents()
        components.year = day.year.toLong()
        components.month = day.monthNumber.toLong()
        components.day = day.dayOfMonth.toLong()
        picker.setDate(checkNotNull(picker.gregorian().dateFromComponents(components)), animated = false)
        (picker.allTargets.single() as PickerChangeTarget).pickerChanged(picker)
        settle()
    }

    private fun UIView.confirm() {
        assertDoneEnabled()
        pressDone()
        assertDoneDisabled()
    }

    private fun UIView.isDoneDisabled() = done().accessibilityTraits and UIAccessibilityTraitNotEnabled != 0uL

    private fun UIView.assertDoneEnabled() = assertFalse(isDoneDisabled(), "Done is disabled")

    private fun UIView.assertDoneDisabled() = assertTrue(isDoneDisabled(), "Done is enabled")

    private fun settle() = repeat(4) { NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05)) }

    private fun UIView.pickers(): List<UIDatePicker> =
        listOfNotNull(this as? UIDatePicker) + subviews.filterIsInstance<UIView>().flatMap { it.pickers() }

    private fun UIView.picker() = pickers().single()

    private fun UIDatePicker.gregorian() = NSCalendar(NSCalendarIdentifierGregorian).also {
        it.timeZone = timeZone ?: calendar.timeZone
    }

    private fun UIDatePicker.shownDay() = dayOf(date)

    private fun UIDatePicker.dayOf(instant: NSDate?): LocalDate {
        val calendar = gregorian()
        val shown = checkNotNull(instant)
        return LocalDate(
            calendar.component(NSCalendarUnitYear, shown).toInt(),
            calendar.component(NSCalendarUnitMonth, shown).toInt(),
            calendar.component(NSCalendarUnitDay, shown).toInt(),
        )
    }

    private fun NSObject.element(label: String): NSObject? {
        if (accessibilityLabel == label) return this
        val children = accessibilityElements.orEmpty() + (this as? UIView)?.subviews.orEmpty()
        return children.firstNotNullOfOrNull { (it as? NSObject)?.element(label) }
    }

    private fun UIView.done() = assertNotNull(element("Done"), "Done is not reachable")

    private fun UIView.pressDone() {
        done().accessibilityActivate()
        settle()
    }
}
