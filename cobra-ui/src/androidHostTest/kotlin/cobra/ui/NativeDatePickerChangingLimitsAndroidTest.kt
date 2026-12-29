package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.Month
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val september = LocalDate(2026, 9, 1)..LocalDate(2026, 9, 20)

private val throughDecember = LocalDate(2026, 9, 1)..LocalDate(2026, 12, 31)

private fun day(dayOfMonth: Int) = LocalDate(2026, 9, dayOfMonth)

/**
 * A date picker's limits and rule can change while it is open. Every case here has a twin with the same name in
 * `NativeDatePickerChangingLimitsTest` for iOS, so the two platforms keep the same rules.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
abstract class NativeDatePickerChangingLimitsCases {
    protected class Picker {
        var shown by mutableStateOf(true)
        val initial = day(18)
        var bounds by mutableStateOf(september)
        var selectable by mutableStateOf<(LocalDate) -> Boolean>({ true })
        var clearLabel by mutableStateOf<String?>(null)
        var cleared = 0
        val picked = mutableListOf<LocalDate>()
    }

    protected val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

    @Composable
    protected abstract fun Content(picker: Picker)

    private fun picking(test: ComposeUiTest.(Picker) -> Unit) = runComposeUiTest {
        val picker = Picker()
        setContent {
            MaterialTheme {
                val saved = rememberSaveableStateHolder()
                if (picker.shown) saved.SaveableStateProvider("date") { Content(picker) }
            }
        }
        dayNode(day(18)).assertIsSelected()
        test(picker)
    }

    private fun ComposeUiTest.dayNode(date: LocalDate): SemanticsNodeInteraction = onNodeWithText(
        java.time.LocalDate.parse(date.toString())
            .format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US)),
        substring = true,
    )

    private fun ComposeUiTest.change(change: () -> Unit) {
        runOnIdle(change)
        waitForIdle()
    }

    private fun ComposeUiTest.choose(date: LocalDate) {
        dayNode(date).assertIsEnabled().performClick()
        waitForIdle()
        dayNode(date).assertIsSelected()
    }

    private fun ComposeUiTest.nextMonth(times: Int = 1) = turnMonths("Change to next month", times)

    private fun ComposeUiTest.previousMonth(times: Int = 1) = turnMonths("Change to previous month", times)

    private fun ComposeUiTest.turnMonths(action: String, times: Int) = repeat(times) { press(action) }

    private fun ComposeUiTest.press(action: String) {
        onNodeWithContentDescription(action).performClick()
        waitForIdle()
    }

    /** Shows the edge of October, then lets go where the calendar returns to September without passing it. */
    private fun ComposeUiTest.swipeTowardsTheNextMonthAndBack(held: Boolean) {
        val october = LocalDate(2026, 10, 5)
        val calendar = onNode(hasScrollToIndexAction())
        calendar.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(-width / 40f, 0f)) }
        }
        waitForIdle()
        dayNode(october).assertExists()
        if (held) settle()
        calendar.performTouchInput {
            repeat(4) { moveBy(Offset(width / 40f, 0f)) }
            advanceEventTime(500)
            up()
        }
        settle()
        dayNode(october).assertIsNotDisplayed()
        dayNode(day(18)).assertIsDisplayed()
    }

    /** Lets a turn or a swipe end. */
    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    /** Closes the picker, changes the limits, and opens it again. */
    private fun ComposeUiTest.reopen(picker: Picker, bounds: LocalDateRange) {
        change { picker.shown = false }
        onNodeWithText(labels.confirm).assertDoesNotExist()
        change { picker.bounds = bounds }
        change { picker.shown = true }
    }

    /** Confirm is offered for [date], which is the day selected. */
    private fun ComposeUiTest.assertCanConfirm(date: LocalDate): SemanticsNodeInteraction {
        dayNode(date).assertIsSelected()
        return onNodeWithText(labels.confirm).assertIsEnabled()
    }

    /** [date] is the day selected, and Confirm is not offered for it. */
    private fun ComposeUiTest.assertCannotConfirm(date: LocalDate): SemanticsNodeInteraction {
        dayNode(date).assertIsSelected()
        return onNodeWithText(labels.confirm).assertIsNotEnabled()
    }

    private fun ComposeUiTest.confirm() {
        onNodeWithText(labels.confirm).assertIsEnabled().performClick()
        waitForIdle()
        onNodeWithText(labels.confirm).assertIsNotEnabled()
    }

    @Test
    fun widerLimitsKeepTheSelectedDay() = picking { picker ->
        change { picker.bounds = day(1)..day(30) }

        dayNode(day(18)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(18)), picker.picked)
    }

    @Test
    fun aDayThatWiderLimitsAllowCanBeChosen() = picking { picker ->
        dayNode(day(25)).assertIsNotEnabled()
        change { picker.bounds = day(1)..day(30) }

        choose(day(25))
        confirm()
        assertEquals(listOf(day(25)), picker.picked)
    }

    @Test
    fun anEarlierLastDayMovesTheSelectionToIt() = picking { picker ->
        change { picker.bounds = day(1)..day(10) }

        dayNode(day(10)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    /** The case of a first day that is always today, with today selected when midnight passes. */
    @Test
    fun aLaterFirstDayMovesTheSelectionToIt() = picking { picker ->
        change { picker.bounds = day(19)..day(20) }

        dayNode(day(19)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(19)), picker.picked)
    }

    @Test
    fun aSelectionMovedToAnotherMonthIsShown() = picking { picker ->
        change { picker.bounds = LocalDate(2026, 6, 1)..LocalDate(2026, 7, 31) }

        dayNode(LocalDate(2026, 7, 31)).assertIsDisplayed().assertIsSelected()
        confirm()
        assertEquals(listOf(LocalDate(2026, 7, 31)), picker.picked)
    }

    @Test
    fun aChoiceTheNewLimitsStillAllowIsKept() = picking { picker ->
        choose(day(5))
        change { picker.bounds = day(1)..day(10) }

        dayNode(day(5)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(5)), picker.picked)
    }

    @Test
    fun aChoiceANewRuleStillAllowsIsKept() = picking { picker ->
        choose(day(5))
        change { picker.selectable = { it != day(18) } }

        dayNode(day(5)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(5)), picker.picked)
    }

    @Test
    fun aDayOutsideTheNewLimitsCannotBeChosen() = picking { picker ->
        dayNode(day(15)).assertIsEnabled()
        change { picker.bounds = day(1)..day(10) }

        dayNode(day(15)).assertIsNotEnabled().performClick()
        waitForIdle()
        dayNode(day(15)).assertIsNotSelected()
        dayNode(day(10)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    @Test
    fun aDayANewRuleRefusesIsNeverReturned() = picking { picker ->
        change { picker.selectable = { it != day(18) } }

        assertCannotConfirm(day(18)).performClick()
        waitForIdle()
        assertEquals(emptyList(), picker.picked)

        choose(day(17))
        confirm()
        assertEquals(listOf(day(17)), picker.picked)
    }

    @Test
    fun aDayTheSameRuleNowRefusesIsNeverReturned() {
        var refused by mutableStateOf<LocalDate?>(null)
        picking { picker ->
            change { picker.selectable = { it != refused } }
            assertCanConfirm(day(18))
            change { refused = day(18) }

            assertCannotConfirm(day(18)).performClick()
            waitForIdle()
            assertEquals(emptyList(), picker.picked)
        }
    }

    /** The rule reads a plain variable, so nothing tells the open picker that its answer changed. */
    @Test
    fun aDayRefusedWithoutNoticeIsNeverReturned() {
        var refused: LocalDate? = null
        picking { picker ->
            change { picker.selectable = { it != refused } }
            assertCanConfirm(day(18))
            refused = day(18)

            onNodeWithText(labels.confirm).performClick()
            waitForIdle()
            assertEquals(emptyList(), picker.picked)
        }
    }

    @Test
    fun aDayTheSameRuleStartsToAllowCanBeChosen() {
        var last by mutableStateOf(day(18))
        picking { picker ->
            change { picker.selectable = { it <= last } }
            dayNode(day(19)).assertIsNotEnabled()
            change { last = day(20) }

            dayNode(day(18)).assertIsSelected()
            choose(day(19))
            confirm()
            assertEquals(listOf(day(19)), picker.picked)
        }
    }

    @Test
    fun aDayTheSameRuleNowRefusesCannotBeChosen() {
        var last by mutableStateOf(day(20))
        picking { picker ->
            change { picker.selectable = { it <= last } }
            dayNode(day(19)).assertIsEnabled()
            change { last = day(18) }

            dayNode(day(19)).assertIsNotEnabled().performClick()
            dayNode(day(19)).assertIsNotSelected()
            dayNode(day(18)).assertIsSelected()
            confirm()
            assertEquals(listOf(day(18)), picker.picked)
        }
    }

    @Test
    fun aSelectionThatIsAllowedAgainCanBeConfirmed() {
        var refused by mutableStateOf<LocalDate?>(null)
        picking { picker ->
            change { picker.selectable = { it != refused } }
            change { refused = day(18) }
            assertCannotConfirm(day(18))
            change { picker.selectable = { true } }
            assertCanConfirm(day(18))

            change { picker.selectable = { it != day(18) } }
            assertCannotConfirm(day(18))
            change { picker.selectable = { true } }

            dayNode(day(18)).assertIsSelected()
            confirm()
            assertEquals(listOf(day(18)), picker.picked)
        }
    }

    @Test
    fun aSelectionMovesToALimitThatTheRuleRefuses() = picking { picker ->
        change {
            picker.selectable = { it != day(10) }
            picker.bounds = day(1)..day(10)
        }
        assertCannotConfirm(day(10))
        change { picker.selectable = { true } }

        dayNode(day(10)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    @Test
    fun severalChangesInARowEachApply() = picking { picker ->
        change { picker.bounds = day(1)..day(10) }
        dayNode(day(10)).assertIsSelected()
        change { picker.bounds = day(1)..day(30) }
        dayNode(day(10)).assertIsSelected()
        dayNode(day(30)).assertIsEnabled()
        change { picker.bounds = day(12)..day(30) }
        dayNode(day(12)).assertIsSelected()
        dayNode(day(10)).assertIsNotEnabled()
        change { picker.bounds = day(12)..day(28) }
        dayNode(day(12)).assertIsSelected()
        dayNode(day(30)).assertIsNotEnabled()

        choose(day(28))
        confirm()
        assertEquals(listOf(day(28)), picker.picked)
    }

    @Test
    fun reopeningOnAnExpiredInitialDayMovesToTheNearestAllowedDay() = picking { picker ->
        reopen(picker, day(1)..day(10))

        dayNode(day(10)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    /** Android restores the choice made before the picker closed; iOS starts again from the initial day. */
    @Test
    fun reopeningAfterTheChosenDayExpiredNeverReturnsIt() = picking { picker ->
        choose(day(5))
        reopen(picker, day(8)..day(20))

        dayNode(day(8)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(8)), picker.picked)
    }

    /** iOS does not save a choice, so this case has no twin. */
    @Test
    fun reopeningRestoresAChoiceThatIsStillAllowed() = picking { picker ->
        choose(day(5))
        reopen(picker, day(1)..day(10))

        dayNode(day(5)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(5)), picker.picked)
    }

    @Test
    fun limitsInTheWrongOrderKeepTheSelectedDayWithoutConfirm() = picking { picker ->
        change { picker.bounds = day(25)..day(10) }

        assertCannotConfirm(day(18)).performClick()
        waitForIdle()
        assertEquals(emptyList(), picker.picked)

        change { picker.bounds = day(1)..day(30) }
        dayNode(day(18)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(18)), picker.picked)
    }

    @Test
    fun limitsBackInOrderMoveTheSelectionToTheNearestOne() = picking { picker ->
        change { picker.bounds = day(25)..day(10) }
        change { picker.bounds = day(1)..day(10) }

        dayNode(day(10)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    @Test
    fun limitsThatAreAllLaterThanTheOldOnesMoveTheSelection() = picking { picker ->
        change { picker.bounds = day(25)..day(30) }

        dayNode(day(25)).assertIsSelected()
        dayNode(day(20)).assertIsNotEnabled()
        confirm()
        assertEquals(listOf(day(25)), picker.picked)
    }

    @Test
    fun limitsThatAreAllEarlierThanTheOldOnesMoveTheSelection() = picking { picker ->
        change { picker.bounds = day(15)..day(20) }
        change { picker.bounds = day(1)..day(10) }

        dayNode(day(10)).assertIsSelected()
        dayNode(day(15)).assertIsNotEnabled()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    @Test
    fun aClearActionThatArrivesAndLeavesKeepsTheChoice() = picking { picker ->
        choose(day(5))
        change { picker.clearLabel = "Clear" }
        onNodeWithText("Clear").assertIsEnabled()
        dayNode(day(5)).assertIsSelected()
        change { picker.clearLabel = null }

        onNodeWithText("Clear").assertDoesNotExist()
        dayNode(day(5)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(5)), picker.picked)
        assertEquals(0, picker.cleared)
    }

    // The cases below cover the calendar that Android redraws, so they have no iOS twin. A refresh is seen as calls
    // to `selectable`.

    @Test
    fun stateThatOnlyAnEarlierRuleReadCausesNoRefresh() {
        var earlier by mutableStateOf(0)
        var current by mutableStateOf(0)
        var calls = 0
        picking { picker ->
            change { picker.selectable = { earlier >= 0 } }
            change { picker.selectable = { calls++; current >= 0 } }
            calls = 0
            change { earlier++ }
            assertEquals(0, calls)

            change { current++ }
            assertTrue(calls > 0)
        }
    }

    /** Material's text entry keeps the dates it was opened with, so they have to follow the latest rule. */
    @Test
    fun aTypedDayFollowsTheLatestRule() = picking { picker ->
        change { picker.bounds = throughDecember }
        change { picker.selectable = { it != day(10) } }
        press("Switch to text input mode")
        change { picker.selectable = { it != day(9) } }

        onNode(hasSetTextAction()).performTextReplacement("09092026")
        waitForIdle()
        onNodeWithText(labels.confirm).assertIsNotEnabled()

        onNode(hasSetTextAction()).performTextReplacement("09102026")
        waitForIdle()
        press("Switch to calendar input mode")
        dayNode(day(9)).assertIsNotEnabled()
        dayNode(day(10)).assertIsSelected()
        confirm()
        assertEquals(listOf(day(10)), picker.picked)
    }

    @Test
    fun aTypedDayThatWiderLimitsAllowIsReturned() = picking { picker ->
        val october = LocalDate(2026, 10, 5)
        press("Switch to text input mode")
        change { picker.bounds = throughDecember }

        onNode(hasSetTextAction()).performTextReplacement("10052026")
        waitForIdle()
        confirm()
        assertEquals(listOf(october), picker.picked)
    }

    @Test
    fun aTypedDayThatNarrowerLimitsExcludeIsNeverReturned() = picking { picker ->
        change { picker.bounds = throughDecember }
        press("Switch to text input mode")
        change { picker.bounds = september }

        onNode(hasSetTextAction()).performTextReplacement("10052026")
        waitForIdle()
        onNodeWithText(labels.confirm).assertIsNotEnabled().performClick()
        waitForIdle()
        assertEquals(emptyList(), picker.picked)
    }

    @Test
    fun stateThatAnEarlierRuleReadForAMonthThatHasLeftCausesNoRefresh() {
        var earlier by mutableStateOf(0)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { it.month != Month.SEPTEMBER || earlier >= 0 }
            }
            nextMonth(times = 3)
            change { picker.selectable = { calls++; true } }
            calls = 0
            change { earlier++ }
            assertEquals(0, calls)
        }
    }

    @Test
    fun stateReadForADayThatNewLimitsExcludeCausesNoRefresh() {
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change { picker.selectable = { calls++; it != day(20) || allowed } }
            calls = 0
            change { allowed = false }
            assertTrue(calls > 0)
            dayNode(day(20)).assertIsNotEnabled()

            change { picker.bounds = day(1)..day(19) }
            calls = 0
            change { allowed = true }
            assertEquals(0, calls)

            change { picker.bounds = september }
            dayNode(day(20)).assertIsEnabled()
        }
    }

    @Test
    fun stateReadForAMonthThatHasLeftCausesNoRefreshAndIsReadAgainOnReturn() {
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { calls++; it != day(5) || allowed }
            }
            dayNode(day(5)).assertIsEnabled()
            nextMonth(times = 3)
            dayNode(LocalDate(2026, 12, 5)).assertIsDisplayed()
            calls = 0
            change { allowed = false }
            assertEquals(0, calls)

            previousMonth(times = 3)
            dayNode(day(5)).assertIsDisplayed().assertIsNotEnabled()
            change { allowed = true }
            dayNode(day(5)).assertIsEnabled()
        }
    }

    /** One turn, so that nothing else changes the calendar after the month has left. */
    @Test
    fun stateReadForTheMonthJustLeftCausesNoRefresh() {
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { calls++; it != LocalDate(2026, 10, 5) || allowed }
            }
            nextMonth()
            val turns = listOf<Pair<() -> Unit, () -> Unit>>(
                { nextMonth() } to { previousMonth() },
                { previousMonth() } to { nextMonth() },
            )
            turns.forEach { (leave, comeBack) ->
                leave()
                dayNode(LocalDate(2026, 10, 5)).assertDoesNotExist()
                calls = 0
                change { allowed = !allowed }
                assertEquals(0, calls)

                comeBack()
                dayNode(LocalDate(2026, 10, 5)).assertIsDisplayed()
                    .run { if (allowed) assertIsEnabled() else assertIsNotEnabled() }
            }
        }
    }

    /** In a month with no day to offer, Material looks for one until it has gone a day past each end of the month. */
    @Test
    fun stateReadForTheDaysBesideAMonthWithNoDayToOfferCausesNoRefresh() {
        val october = LocalDate(2026, 10, 1)..LocalDate(2026, 10, 31)
        val beside = setOf(LocalDate(2026, 9, 30), LocalDate(2026, 11, 1))
        var besideAllowed by mutableStateOf(true)
        var octoberAllowed by mutableStateOf(false)
        var calls = 0
        picking { picker ->
            change { picker.bounds = throughDecember }
            nextMonth()
            change {
                picker.selectable = {
                    calls++
                    if (it in october) octoberAllowed else it !in beside || besideAllowed
                }
            }
            dayNode(october.start).assertIsDisplayed().assertIsNotEnabled()
            calls = 0
            change { besideAllowed = false }
            assertEquals(0, calls)

            change { octoberAllowed = true }
            dayNode(october.start).assertIsEnabled()
            dayNode(october.endInclusive).assertIsEnabled()
        }
    }

    /** Halfway through a turn two months are drawn and only one of them is the month on display. */
    @Test
    fun stateReadForANeighbouringMonthStillDrawnRefreshesIt() {
        val october = LocalDate(2026, 10, 1)
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { calls++; it != october || allowed }
            }
            mainClock.autoAdvance = false
            onNodeWithContentDescription("Change to next month").performClick()
            mainClock.advanceTimeBy(100)
            onNodeWithText("September 2026").assertIsDisplayed()
            dayNode(day(5)).assertExists()
            dayNode(october).assertIsEnabled()

            calls = 0
            runOnIdle { allowed = false }
            mainClock.advanceTimeBy(64)
            assertTrue(calls > 0)
            onNodeWithText("September 2026").assertIsDisplayed()
            dayNode(day(5)).assertExists()
            dayNode(october).assertIsNotEnabled()

            mainClock.autoAdvance = true
            waitForIdle()
            dayNode(october).assertIsDisplayed().assertIsNotEnabled()
        }
    }

    /** A month still watched after it left would cost one more refresh, when it changes or when it comes back. */
    @Test
    fun aMonthThatHasLeftIsNoLongerWatched() {
        val forward = "Change to next month"
        val back = "Change to previous month"
        val turns = listOf(
            Triple(9, listOf(forward), listOf(back)),
            Triple(9, List(3) { forward }, List(3) { back }),
            Triple(10, listOf(back), listOf(forward)),
            Triple(9, listOf("Switch to text input mode"), listOf("Switch to calendar input mode")),
        )
        val withAnotherRefresh = mutableListOf<String>()
        // The change arrives long after the month has left, or at once.
        for (waits in listOf(true, false)) for ((month, leave, comeBack) in turns) {
            val date = LocalDate(2026, month, 5)
            var allowed by mutableStateOf(true)
            var calls = 0
            picking { picker ->
                change {
                    picker.bounds = throughDecember
                    picker.selectable = { calls++; it != date || allowed }
                }
                if (month == 10) nextMonth()
                val callsToComeBack = listOf(false, true).map { changes ->
                    settle()
                    leave.forEach { press(it) }
                    if (waits) settle()
                    calls = 0
                    if (changes) change { allowed = false }
                    comeBack.forEach { press(it) }
                    calls
                }
                dayNode(date).assertIsDisplayed().assertIsNotEnabled()
                if (callsToComeBack.distinct().size > 1) withAnotherRefresh += "$month $leave $waits: $callsToComeBack"
            }
        }
        assertEquals(emptyList(), withAnotherRefresh)
    }

    /** The calendar may keep a month that was only partly shown. Once it is left behind, it must not be watched. */
    @Test
    fun aMonthSeenInAnUnfinishedSwipeIsNotWatchedOnceItHasLeft() {
        val october = LocalDate(2026, 10, 5)
        for (held in listOf(false, true)) {
            var allowed by mutableStateOf(true)
            var calls = 0
            picking { picker ->
                change {
                    picker.bounds = LocalDate(2026, 1, 1)..LocalDate(2026, 12, 31)
                    picker.selectable = { calls++; it != october || allowed }
                }
                swipeTowardsTheNextMonthAndBack(held)
                previousMonth()
                dayNode(october).assertDoesNotExist()
                calls = 0
                change { allowed = false }
                assertEquals(0, calls)
            }
        }
    }

    /** Text entry asks about the day that was typed. Only the selected day may be watched afterwards. */
    @Test
    fun aDayTypedAndThenReplacedIsNotWatched() {
        val october = LocalDate(2026, 10, 5)
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { calls++; it != october || allowed }
            }
            press("Switch to text input mode")
            settle()
            for (typed in listOf("10052026", "09102026")) {
                onNode(hasSetTextAction()).performTextReplacement(typed)
                waitForIdle()
                onNodeWithText(labels.confirm).assertIsEnabled()
            }
            calls = 0
            change { allowed = false }
            assertEquals(0, calls)
            onNodeWithText(labels.confirm).assertIsEnabled()

            press("Switch to calendar input mode")
            dayNode(day(10)).assertIsSelected()
            calls = 0
            change { allowed = true }
            assertEquals(0, calls)
        }
    }

    @Test
    fun aMonthSeenInAnUnfinishedSwipeShowsItsNewAnswerWhenItArrives() {
        val october = LocalDate(2026, 10, 5)
        for (held in listOf(false, true)) {
            var allowed by mutableStateOf(true)
            picking { picker ->
                change {
                    picker.bounds = throughDecember
                    picker.selectable = { it != october || allowed }
                }
                repeat(2) {
                    swipeTowardsTheNextMonthAndBack(held)
                    change { allowed = !allowed }
                    nextMonth()
                    dayNode(october).assertIsDisplayed().run { if (allowed) assertIsEnabled() else assertIsNotEnabled() }
                    previousMonth()
                    settle()
                }
            }
        }
    }

    /** However the month was reached, it is watched for as long as it stays. */
    @Test
    fun aDayStaysCurrentAfterEachWayOfReachingItsMonth() {
        val october = LocalDate(2026, 10, 5)
        var allowed by mutableStateOf(true)
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { it != october || allowed }
            }
            val visits = listOf<ComposeUiTest.() -> Unit>(
                { nextMonth() },
                {
                    previousMonth()
                    settle()
                    change { allowed = !allowed }
                    nextMonth()
                },
                {
                    nextMonth(times = 2)
                    settle()
                    change { allowed = !allowed }
                    previousMonth(times = 2)
                },
            )
            for (visit in visits) {
                visit()
                repeat(2) {
                    settle()
                    dayNode(october).assertIsDisplayed().run { if (allowed) assertIsEnabled() else assertIsNotEnabled() }
                    change { allowed = !allowed }
                    dayNode(october).run { if (allowed) assertIsEnabled() else assertIsNotEnabled() }
                }
            }
        }
    }

    @Test
    fun aSelectedDayInAMonthThatHasLeftStillDecidesConfirm() {
        var allowed by mutableStateOf(true)
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { it != day(18) || allowed }
            }
            nextMonth(times = 3)
            dayNode(LocalDate(2026, 12, 5)).assertIsDisplayed()
            onNodeWithText(labels.confirm).assertIsEnabled()

            change { allowed = false }
            onNodeWithText(labels.confirm).assertIsNotEnabled()
            change { allowed = true }
            confirm()
            assertEquals(listOf(day(18)), picker.picked)
        }
    }

    @Test
    fun stateReadForADayNoLongerSelectedCausesNoRefresh() {
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { calls++; it != day(18) || allowed }
            }
            nextMonth(times = 3)
            choose(LocalDate(2026, 12, 5))
            calls = 0
            change { allowed = false }
            assertEquals(0, calls)
            onNodeWithText(labels.confirm).assertIsEnabled()
        }
    }

    /** The picker asks about its initial day as it opens, also when it restores another choice. */
    @Test
    fun stateReadForAnInitialDayThatIsNotSelectedCausesNoRefresh() {
        val december = LocalDate(2026, 12, 5)
        var allowed by mutableStateOf(true)
        var calls = 0
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { calls++; it != picker.initial || allowed }
            }
            nextMonth(times = 3)
            choose(december)
            reopen(picker, throughDecember)
            assertCanConfirm(december)
            calls = 0
            change { allowed = false }
            assertEquals(0, calls)
            assertCanConfirm(december)
        }
    }

    /** The calendar keeps the months beside the one on display drawn, so their days must stay current as well. */
    @Test
    fun aDayInANeighbouringMonthShowsItsNewAnswerWhenItArrives() {
        val october = LocalDate(2026, 10, 5)
        var allowed by mutableStateOf(true)
        picking { picker ->
            change {
                picker.bounds = throughDecember
                picker.selectable = { it != october || allowed }
            }
            nextMonth()
            dayNode(october).assertIsDisplayed().assertIsEnabled()
            previousMonth()
            change { allowed = false }
            nextMonth()
            dayNode(october).assertIsDisplayed().assertIsNotEnabled()

            nextMonth()
            change { allowed = true }
            previousMonth()
            dayNode(october).assertIsDisplayed().assertIsEnabled()
        }
    }
}

class NativeDatePickerContentChangingLimitsAndroidTest : NativeDatePickerChangingLimitsCases() {
    @Composable
    override fun Content(picker: Picker) = NativeDatePickerContent(
        initial = picker.initial, labels = labels, bounds = picker.bounds, selectable = picker.selectable,
        clearActionLabel = picker.clearLabel, onClear = picker.clearLabel?.let { { picker.cleared++ } },
        onPicked = { picker.picked += it },
    )
}

class NativeDatePickerSheetChangingLimitsAndroidTest : NativeDatePickerChangingLimitsCases() {
    @Composable
    override fun Content(picker: Picker) = NativeDatePickerSheet(
        environment = rememberNativePresentationEnvironment { it() },
        labels = labels, title = "Date", initial = picker.initial, bounds = picker.bounds,
        selectable = picker.selectable, clearActionLabel = picker.clearLabel,
        onClear = picker.clearLabel?.let { { picker.cleared++ } },
        onPicked = { picker.picked += it }, onDismissRequest = {},
    )
}
