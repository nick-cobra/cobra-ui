package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.window.ComposeUIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierBuddhist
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
import platform.UIKit.UICalendarView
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
    private var initial: LocalDate? = day(18)
    private var bounds by mutableStateOf<ClosedRange<LocalDate>?>(day(1)..day(20))
    private var selectable by mutableStateOf<(LocalDate) -> Boolean>({ true })
    private var clearLabel by mutableStateOf<String?>(null)
    private var cleared = 0
    private val picked = mutableListOf<LocalDate>()
    private var beforePicker by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var afterPicker by mutableStateOf<(@Composable () -> Unit)?>(null)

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
    fun aSelectionMovedToAnotherMonthIsShown() = picking(::showsTheMonthTheSelectionMovesTo)

    /** The same case where UIKit counts years from another era. Only iOS shows the person's own calendar. */
    @Test
    fun aSelectionMovedToAnotherMonthIsShownInABuddhistCalendar() = withLocale("th_TH") {
        picking { view ->
            assertEquals(NSCalendarIdentifierBuddhist, view.picker().calendar.calendarIdentifier)
            showsTheMonthTheSelectionMovesTo(view)
        }
    }

    private fun showsTheMonthTheSelectionMovesTo(view: UIView) {
        assertEquals(2026 to 9, view.picker().shownMonth())
        change { bounds = LocalDate(2026, 6, 1)..LocalDate(2026, 7, 31) }

        assertEquals(LocalDate(2026, 7, 31), view.picker().shownDay())
        assertEquals(2026 to 7, view.picker().shownMonth())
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
    fun aChoiceANewRuleStillAllowsIsKept() = picking { view ->
        view.choose(day(5))
        change { selectable = { it != day(18) } }

        assertEquals(day(5), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(5)), picked)
    }

    @Test
    fun aDayOutsideTheNewLimitsCannotBeChosen() = picking { view ->
        change { bounds = day(1)..day(10) }

        assertEquals(day(10), view.picker().dayOf(view.picker().maximumDate))
        view.tap(day(15))
        assertEquals(day(10), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    @Test
    fun aDayANewRuleRefusesIsNeverReturned() = picking { view ->
        change { selectable = { it != day(18) } }

        view.assertCannotConfirm(day(18))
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
            view.assertCanConfirm(day(18))
            change { refused = day(18) }

            view.assertCannotConfirm(day(18))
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
            view.assertCanConfirm(day(18))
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

            assertEquals(day(18), view.picker().shownDay())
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

            view.assertCanConfirm(day(18))
            view.choose(day(19))
            view.assertCannotConfirm(day(19))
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
            view.assertCannotConfirm(day(18))
            change { selectable = { true } }
            view.assertCanConfirm(day(18))

            change { selectable = { it != day(18) } }
            view.assertCannotConfirm(day(18))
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
        view.assertCannotConfirm(day(10))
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
            view.assertCannotConfirm(day(12))
            change { refused = null }

            assertEquals(day(12), view.picker().shownDay())
            view.confirm()
            assertEquals(listOf(day(12)), picked)
        }
    }

    /**
     * The rule refuses the day after one frame is composed, and allows it again before the next one is. Android
     * asks the rule in composition only, so this case has no twin.
     */
    @Test
    fun aRefusalThatEndsBeforeTheNextFrameLeavesTheDayConfirmable() {
        var refused by mutableStateOf<LocalDate?>(null)
        val refusedBetweenFrames = mutableListOf<LocalDate?>()
        picking { view ->
            change { selectable = { it != refused } }
            view.assertCanConfirm(day(18))
            change {
                beforePicker = { SideEffect { if (refusedBetweenFrames.isEmpty()) refused = day(18) } }
                afterPicker = {
                    LaunchedEffect(Unit) {
                        refusedBetweenFrames += refused
                        refused = null
                    }
                }
                bounds = day(1)..day(30)
            }

            assertEquals(listOf<LocalDate?>(day(18)), refusedBetweenFrames)
            assertEquals(day(18), view.picker().shownDay())
            view.confirm()
            assertEquals(listOf(day(18)), picked)
        }
    }

    @Test
    fun severalChangesInARowEachApply() = picking { view ->
        change { bounds = day(1)..day(10) }
        assertEquals(day(10), view.picker().shownDay())
        change { bounds = day(1)..day(30) }
        assertEquals(day(10), view.picker().shownDay())
        assertEquals(day(30), view.picker().dayOf(view.picker().maximumDate))
        change { bounds = day(12)..day(30) }
        assertEquals(day(12), view.picker().shownDay())
        assertEquals(day(12), view.picker().dayOf(view.picker().minimumDate))
        change { bounds = day(12)..day(28) }
        assertEquals(day(12), view.picker().shownDay())
        assertEquals(day(28), view.picker().dayOf(view.picker().maximumDate))

        view.choose(day(28))
        view.confirm()
        assertEquals(listOf(day(28)), picked)
    }

    @Test
    fun reopeningOnAnExpiredInitialDayMovesToTheNearestAllowedDay() = picking { view ->
        reopen(view, day(1)..day(10))

        assertEquals(day(10), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    /** iOS starts again from the initial day; Android restores the choice made before the picker closed. */
    @Test
    fun reopeningAfterTheChosenDayExpiredNeverReturnsIt() = picking { view ->
        view.choose(day(5))
        reopen(view, day(8)..day(20))

        assertEquals(day(18), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(18)), picked)
    }

    @Test
    fun limitsInTheWrongOrderKeepTheSelectedDayWithoutConfirm() = picking { view ->
        change { bounds = day(25)..day(10) }

        view.assertDoneDisabled()
        assertEquals(day(18), view.picker().shownDay())
        view.assertNothingChangesAnyMore()
        view.assertCannotConfirm(day(18))
        view.pressDone()
        assertEquals(emptyList(), picked)

        change { bounds = day(1)..day(30) }
        assertEquals(day(18), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(18)), picked)
    }

    @Test
    fun limitsBackInOrderMoveTheSelectionToTheNearestOne() = picking { view ->
        change { bounds = day(25)..day(10) }
        change { bounds = day(1)..day(10) }

        assertEquals(day(10), view.picker().shownDay())
        view.confirm()
        assertEquals(listOf(day(10)), picked)
    }

    @Test
    fun limitsThatAreAllLaterThanTheOldOnesMoveTheSelection() = picking { view ->
        change { bounds = day(25)..day(30) }

        assertEquals(day(25), view.picker().shownDay())
        assertEquals(day(25), view.picker().dayOf(view.picker().minimumDate))
        assertEquals(day(30), view.picker().dayOf(view.picker().maximumDate))
        view.confirm()
        assertEquals(listOf(day(25)), picked)
    }

    @Test
    fun limitsThatAreAllEarlierThanTheOldOnesMoveTheSelection() {
        bounds = day(15)..day(20)
        picking { view ->
            change { bounds = day(1)..day(10) }

            assertEquals(day(10), view.picker().shownDay())
            assertEquals(day(1), view.picker().dayOf(view.picker().minimumDate))
            assertEquals(day(10), view.picker().dayOf(view.picker().maximumDate))
            view.confirm()
            assertEquals(listOf(day(10)), picked)
        }
    }

    /** UIKit cannot show an empty range, so every day can be tapped. Android greys them all out. */
    @Test
    fun aDayTappedWithLimitsInTheWrongOrderCannotBeConfirmed() {
        val tapped = LocalDate(2026, 12, 15)
        initial = null
        bounds = finiteNativeDateBounds(LocalDate(2026, 12, 20), LocalDate(2026, 12, 10))
        picking { view ->
            assertNull(view.picker().minimumDate)
            assertNull(view.picker().maximumDate)
            view.assertDoneDisabled()

            view.choose(tapped)
            view.assertCannotConfirm(tapped)
            view.pressDone()
            assertEquals(emptyList(), picked)
        }
    }

    @Test
    fun aClearActionThatArrivesAndLeavesKeepsTheChoice() = picking { view ->
        view.choose(day(5))
        change { clearLabel = "Clear" }
        assertNotNull(view.element("Clear"))
        assertEquals(day(5), view.picker().shownDay())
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
                beforePicker?.invoke()
                if (shown) {
                    NativeDatePickerContent(
                        initial = initial, labels = labels, bounds = bounds, selectable = selectable,
                        clearActionLabel = clearLabel, onClear = clearLabel?.let { { cleared++ } },
                        onPicked = { picked += it },
                    )
                }
                afterPicker?.invoke()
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
            initial?.let { assertEquals(it, controller.view.picker().shownDay()) }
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
    private fun UIView.tap(day: LocalDate) {
        val picker = picker()
        val components = NSDateComponents()
        components.year = day.year.toLong()
        components.month = day.monthNumber.toLong()
        components.day = day.dayOfMonth.toLong()
        picker.setDate(checkNotNull(picker.gregorian().dateFromComponents(components)), animated = false)
        (picker.allTargets.single() as PickerChangeTarget).pickerChanged(picker)
        settle()
    }

    private fun UIView.choose(day: LocalDate) {
        tap(day)
        assertEquals(day, picker().shownDay())
    }

    /** Closes the picker, changes the limits, and opens it again. */
    private fun reopen(view: UIView, newBounds: LocalDateRange) {
        change { shown = false }
        assertEquals(emptyList(), view.pickers())
        change { bounds = newBounds }
        change { shown = true }
    }

    private fun UIView.confirm() {
        assertDoneEnabled()
        pressDone()
        assertDoneDisabled()
    }

    private fun UIView.isDoneDisabled() = done().accessibilityTraits and UIAccessibilityTraitNotEnabled != 0uL

    private fun UIView.assertDoneEnabled() = assertFalse(isDoneDisabled(), "Done is disabled")

    private fun UIView.assertDoneDisabled() = assertTrue(isDoneDisabled(), "Done is enabled")

    /** Done is offered for [day], which is the day selected. */
    private fun UIView.assertCanConfirm(day: LocalDate) {
        assertEquals(day, picker().shownDay())
        assertDoneEnabled()
    }

    /** [day] is the day selected, and Done is not offered for it. */
    private fun UIView.assertCannotConfirm(day: LocalDate) {
        assertEquals(day, picker().shownDay())
        assertDoneDisabled()
    }

    /** The day on display stays, and Compose applies no change to any state, so the pending day stays as well. */
    private fun UIView.assertNothingChangesAnyMore() {
        val day = picker().shownDay()
        val changes = mutableListOf<Any>()
        val observer = Snapshot.registerApplyObserver { changed, _ -> changes.addAll(changed) }
        try {
            repeat(5) {
                settle()
                assertEquals(day, picker().shownDay())
            }
        } finally {
            observer.dispose()
        }
        assertEquals(emptyList(), changes)
    }

    private fun settle() = repeat(4) { NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05)) }

    private fun UIView.pickers(): List<UIDatePicker> =
        listOfNotNull(this as? UIDatePicker) + subviews.filterIsInstance<UIView>().flatMap { it.pickers() }

    private fun UIView.picker() = pickers().single()

    private fun UIDatePicker.gregorian() = NSCalendar(NSCalendarIdentifierGregorian).also {
        it.timeZone = timeZone ?: calendar.timeZone
    }

    private fun UIDatePicker.shownDay() = dayOf(date)

    /**
     * The Gregorian year and month that the calendar has on screen, which can differ from the selected day's. UIKit
     * gives them in the person's calendar, which it attaches to the components.
     */
    private fun UIDatePicker.shownMonth(): Pair<Int, Int> {
        val shown = dayOf(calendars().single().visibleDateComponents.date)
        return shown.year to shown.monthNumber
    }

    private fun UIView.calendars(): List<UICalendarView> =
        listOfNotNull(this as? UICalendarView) + subviews.filterIsInstance<UIView>().flatMap { it.calendars() }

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
