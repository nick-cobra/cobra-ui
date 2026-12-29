package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.toSize
import kotlinx.datetime.LocalDate
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

@Composable
private fun DateDialog(
    initial: LocalDate?,
    title: String = "Date",
    bounds: ClosedRange<LocalDate>? = null,
    selectable: (LocalDate) -> Boolean = { true },
    clearActionLabel: String? = null,
    onClear: (() -> Unit)? = null,
    onPicked: (LocalDate) -> Unit = {},
    onDismissRequest: () -> Unit = {},
) = NativeDatePickerSheet(
    title = title, initial = initial, environment = rememberNativePresentationEnvironment { it() }, labels = labels,
    bounds = bounds, selectable = selectable, clearActionLabel = clearActionLabel, onClear = onClear,
    onPicked = onPicked, onDismissRequest = onDismissRequest,
)

/** A phone in landscape is too short for the dialog's calendar. One dp is one pixel. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h360dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeDatePickerLandscapeTest {
    private val august31 = "Monday, August 31, 2026"
    private val august1 = "Saturday, August 1, 2026"

    @Test
    fun theLastWeekCanBeReachedAndChosen() = inLandscape { picked ->
        swipeUpTo(august31)
        choose(august31)
        assertEquals(listOf(LocalDate(2026, 8, 31)), picked)
    }

    @Test
    fun theFirstWeekCanBeReachedAgainAndChosen() = inLandscape { picked ->
        repeat(3) { swipeUp() }
        val before = top(august1)
        swipeDown()
        val after = top(august1)
        swipeUntil(august1) { swipeDown() }
        choose(august1)
        assertEquals(listOf(LocalDate(2026, 8, 1)), picked)
        assertTrue(after > before, "The swipe down moved the calendar from $before to $after")
    }

    @Test
    fun theActionsStayOnScreenAndTheMonthsStillTurnSideways() = inLandscape {
        for (label in listOf(labels.confirm, labels.cancel)) assertTrue(isWhole(label), label)
        swipeUpTo(august31)
        for (label in listOf(labels.confirm, labels.cancel)) assertTrue(isWhole(label), label)

        val calendar = calendar()
        drag(calendar.center + Offset(140f, 0f), calendar.center - Offset(140f, 0f))
        onNodeWithText("September 2026").assertExists()
        onNodeWithText("Tuesday, September 15, 2026", substring = true).assertIsDisplayed()
    }

    private fun inLandscape(test: ComposeUiTest.(picked: List<LocalDate>) -> Unit) = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        setContent { MaterialTheme { DateDialog(LocalDate(2026, 8, 14), onPicked = { picked += it }) } }
        waitForIdle()
        test(picked)
    }

    private fun ComposeUiTest.choose(day: String) {
        onNodeWithText(day, substring = true).performTouchInput { click() }
        waitForIdle()
        onNodeWithText(labels.confirm).performTouchInput { click() }
        waitForIdle()
    }

    /** The lower part of the dialog above its actions, where the weeks are before and after a swipe. */
    private fun ComposeUiTest.calendar(): Rect {
        val confirm = onNodeWithText(labels.confirm).fetchSemanticsNode().boundsInRoot
        val dialog = onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        return Rect(dialog.center.x - 160, confirm.top - 100, dialog.center.x + 160, confirm.top)
    }

    private fun ComposeUiTest.swipeUp() = calendar().let { drag(it.bottomCenter - Offset(0f, 5f), it.topCenter) }

    private fun ComposeUiTest.swipeDown() = calendar().let { drag(it.topCenter, it.bottomCenter - Offset(0f, 5f)) }

    private fun ComposeUiTest.drag(from: Offset, to: Offset) {
        val dialog = onNode(isDialog())
        val origin = dialog.fetchSemanticsNode().positionInRoot
        dialog.performTouchInput { swipe(from - origin, to - origin) }
        waitForIdle()
    }

    private fun ComposeUiTest.swipeUpTo(day: String) = swipeUntil(day) { swipeUp() }

    /** Swipes at most five times, until [day] has its whole height on screen above the actions. */
    private fun ComposeUiTest.swipeUntil(day: String, swipe: () -> Unit) {
        var swipes = 0
        while (!isWhole(day) && swipes++ < 5) swipe()
        assertTrue(isWhole(day), "$day: ${onNodeWithText(day, substring = true).fetchSemanticsNode().boundsInWindow}")
        val confirm = onNodeWithText(labels.confirm).fetchSemanticsNode().boundsInWindow
        val bounds = onNodeWithText(day, substring = true).fetchSemanticsNode().boundsInWindow
        assertTrue(bounds.bottom <= confirm.top, "$day: $bounds, ${labels.confirm}: $confirm")
    }

    private fun ComposeUiTest.top(day: String): Float =
        onNodeWithText(day, substring = true).fetchSemanticsNode().positionInRoot.y

    private fun ComposeUiTest.isWhole(text: String): Boolean =
        onNodeWithText(text, substring = true).fetchSemanticsNode().run { boundsInWindow.size == size.toSize() }
}

/** The month on display when the picker opens, and that nothing but the person changes it afterwards. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeDatePickerOpeningMonthTest {
    private fun day(year: Int, month: Int, day: Int) = LocalDate(year, month, day)

    private fun monthsFromToday(months: Long): YearMonth = YearMonth.now().plusMonths(months)

    private fun YearMonth.limits() = LocalDate(year, monthValue, 1)..LocalDate(year, monthValue, 28)

    private fun YearMonth.name(): String = format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))

    /** [name] is on display, no day is selected and nothing can be confirmed. */
    private fun ComposeUiTest.assertBlankMonth(name: String) {
        onNodeWithText(name).assertIsDisplayed()
        onAllNodes(isSelected()).assertCountEquals(0)
        onNodeWithText(labels.confirm).assertIsNotEnabled()
    }

    private fun opens(
        month: String,
        initial: LocalDate? = null,
        bounds: ClosedRange<LocalDate>? = null,
        selectable: (LocalDate) -> Boolean = { true },
    ) = runComposeUiTest {
        setContent { MaterialTheme { DateDialog(initial, bounds = bounds, selectable = selectable) } }
        waitForIdle()
        assertBlankMonth(month)
    }

    @Test
    fun laterLimitsOpenOnTheirFirstMonth() = opens("March 2100", bounds = day(2100, 3, 1)..day(2100, 9, 30))

    @Test
    fun earlierLimitsOpenOnTheirLastMonth() = opens("December 2005", bounds = day(1990, 1, 1)..day(2005, 12, 31))

    @Test
    fun anInitialDayWhoseNearestLimitIsRefusedOpensOnTheMonthOfThatLimit() = opens(
        "September 2100", initial = day(2100, 12, 25), bounds = day(2100, 3, 1)..day(2100, 9, 30),
        selectable = { it != day(2100, 9, 30) },
    )

    @Test
    fun limitsAroundTodayOrNoneOpenOnTodaysMonth() {
        opens(monthsFromToday(0).name())
        opens(monthsFromToday(0).name(), bounds = monthsFromToday(-1).limits().start..monthsFromToday(1).limits().start)
    }

    @Test
    fun aRestoredPickerKeepsTheMonthThePersonPagedTo() = runComposeUiTest {
        var shown by mutableStateOf(true)
        setContent {
            MaterialTheme {
                val saved = rememberSaveableStateHolder()
                if (shown) saved.SaveableStateProvider("date") { DateDialog(initial = null) }
            }
        }
        nextMonth(times = 2)
        for (show in listOf(false, true)) {
            runOnIdle { shown = show }
            waitForIdle()
            onAllNodesWithText(labels.confirm).assertCountEquals(if (show) 1 else 0)
        }
        assertBlankMonth(monthsFromToday(2).name())
    }

    @Test
    fun changedLimitsKeepTheMonthThePersonPagedToInTheDialog() = changedLimitsKeepTheMonth { DateDialog(null, bounds = it) }

    @Test
    fun changedLimitsKeepTheMonthThePersonPagedToInTheContent() = changedLimitsKeepTheMonth {
        NativeDatePickerContent(initial = null, labels = labels, bounds = it, onPicked = {})
    }

    private fun changedLimitsKeepTheMonth(picker: @Composable (ClosedRange<LocalDate>?) -> Unit) {
        val shown = monthsFromToday(2)
        for (changed in listOf(shown.limits(), day(1990, 1, 1)..day(2005, 12, 31))) runComposeUiTest {
            var bounds by mutableStateOf<ClosedRange<LocalDate>?>(null)
            setContent { MaterialTheme { picker(bounds) } }
            nextMonth(times = 2)
            assertBlankMonth(shown.name())

            runOnIdle { bounds = changed }
            waitForIdle()
            assertBlankMonth(shown.name())
        }
    }

    private fun ComposeUiTest.nextMonth(times: Int) = repeat(times) {
        onNodeWithContentDescription("Change to next month").performClick()
        waitForIdle()
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeDatePickerDialogAndroidTest {
    @Test
    fun aClearCallbackWithoutALabelIsNeverCalled() = pressingCancelOnlyDismisses(clearActionLabel = null, hasCallback = true)

    @Test
    fun aClearLabelWithoutACallbackIsNotShown() = pressingCancelOnlyDismisses(clearActionLabel = "Clear", hasCallback = false)

    private fun pressingCancelOnlyDismisses(clearActionLabel: String?, hasCallback: Boolean) = runComposeUiTest {
        val calls = mutableListOf<String>()
        setContent {
            MaterialTheme {
                DateDialog(
                    initial = LocalDate(2026, 9, 18), clearActionLabel = clearActionLabel,
                    onClear = if (hasCallback) ({ calls += "clear" }) else null,
                    onPicked = { calls += "picked" }, onDismissRequest = { calls += "dismiss" },
                )
            }
        }
        onNodeWithText("Clear").assertDoesNotExist()
        onNodeWithText("Cancel").performClick()
        waitForIdle()

        assertEquals(listOf("dismiss"), calls)
    }

    @Test
    fun theTitleTakesThePlaceOfMaterialsHeading() {
        val ends = Heading(title = "Ends", date = "Sep 18, 2026")
        val material = Heading(title = "Select date", date = "Sep 18, 2026")
        runComposeUiTest {
            setContent {
                MaterialTheme { NativeDatePickerContent(initial = LocalDate(2026, 9, 18), labels = labels, onPicked = {}) }
            }
            material.read(this)
        }
        runComposeUiTest {
            setContent { MaterialTheme { DateDialog(LocalDate(2026, 9, 18), title = "Ends") } }
            for (mode in listOf("calendar", "text input")) {
                if (mode == "text input") {
                    onNodeWithContentDescription("Switch to text input mode").performClick()
                    waitForIdle()
                }
                onNodeWithText("Select date").assertDoesNotExist()
                ends.read(this)
                assertEquals(material.style, ends.style, mode)
                assertEquals(material.toDate, ends.toDate, mode)
            }
        }
    }

    /** The small [title] and the line with the chosen [date] below it. */
    private class Heading(val title: String, val date: String) {
        lateinit var style: List<Any>
        var toDate = Offset.Unspecified

        fun read(test: ComposeUiTest) = with(test) {
            val (first, second) = listOf(title, date).map { onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
            assertTrue(first.bottom <= second.top, "$title: $first, $date: $second")
            style = textLayout(title).layoutInput.style.run { listOf(color, fontSize, lineHeight, fontWeight ?: "", letterSpacing) }
            toDate = second.topLeft - first.bottomLeft
        }
    }

    @Test
    fun aLongTitleWrapsAndAnEmptyOneKeepsItsLine() {
        val long = "The last day on which this player can still train with the team"
        val heights = listOf("Ends", long, "").associateWith { title ->
            var top = 0f
            runComposeUiTest {
                setContent { MaterialTheme { DateDialog(LocalDate(2026, 9, 18), title = title) } }
                val dialog = onNode(isDialog()).fetchSemanticsNode()
                val date = onNodeWithText("Sep 18, 2026").assertIsDisplayed().fetchSemanticsNode()
                if (title == long) {
                    val layout = textLayout(long)
                    assertTrue(layout.lineCount > 1 && !layout.hasVisualOverflow)
                    assertEquals(long.length, layout.getLineEnd(layout.lineCount - 1))
                    val shown = onNodeWithText(long).assertIsDisplayed().fetchSemanticsNode()
                    assertEquals(shown.size.toSize(), shown.boundsInWindow.size)
                    assertTrue(shown.boundsInRoot.bottom <= date.boundsInRoot.top)
                }
                top = date.boundsInRoot.top - dialog.boundsInRoot.top
            }
            top
        }
        assertEquals(heights["Ends"], heights[""], "$heights")
    }

    @Test
    fun theEmbeddedContentKeepsMaterialsHeading() = runComposeUiTest {
        setContent {
            MaterialTheme { NativeDatePickerContent(initial = LocalDate(2026, 9, 18), labels = labels, onPicked = {}) }
        }
        onNodeWithText("Select date").assertIsDisplayed()
    }
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.textLayout(label: String): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
    return layouts.single()
}
