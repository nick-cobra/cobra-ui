package cobra.ui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val BODY = "sheet-body"

/** Back as a gesture that reports its progress, which is what makes Material shrink a sheet. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeSheetBackGestureTest {
    private var guarded by mutableStateOf(false)
    private var open by mutableStateOf(true)
    private val events = mutableListOf<String>()

    /** A guard whose answer Compose cannot observe. */
    private var refuse = true
    private var asked = 0

    @Test
    fun aGuardedLargeSheetKeepsItsWidth() = runComposeUiTest {
        guarded = true
        showSheet(NativeSheetDetent.Large)
        assertTheGestureChangesNothing()
    }

    @Test
    fun aMediumSheetGuardedAtItsPartialHeightKeepsItsWidth() = runComposeUiTest {
        showSheet(NativeSheetDetent.Medium)
        onNodeWithText("Save").assertIsNotDisplayed()
        guarded = true
        assertTheGestureChangesNothing()
        onNodeWithText("Save").assertIsNotDisplayed()
    }

    @Test
    fun aStepSheetWithDismissGuardedKeepsItsWidth() = runComposeUiTest {
        showSteps(dismissGuarded = { guarded })
        guarded = true
        assertTheGestureChangesNothing()
    }

    @Test
    fun aStepSheetWhoseDismissGuardReadsComposeStateKeepsItsWidth() = runComposeUiTest {
        showSteps(dismissGuard = { guarded })
        guarded = true
        assertTheGestureChangesNothing()
    }

    @Test
    fun aHeldSheetKeepsItsWidthWithoutAGuard() = runComposeUiTest {
        showSheet(NativeSheetDetent.Large, hold = true)
        assertTheGestureChangesNothing()
    }

    @Test
    fun anUnguardedSheetFollowsTheGestureAndIsDismissedOnce() = runComposeUiTest {
        showSheet(NativeSheetDetent.Large)
        assertTheSheetFollowsTheGesture()
        assertEquals(listOf("request"), events)
    }

    @Test
    fun anUnguardedStepSheetFollowsTheGestureAndIsDismissedOnce() = runComposeUiTest {
        showSteps()
        assertTheSheetFollowsTheGesture()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun aGuardedExpandedMediumSheetCollapsesAtFullWidthAndThenStays() = runComposeUiTest {
        showSheet(NativeSheetDetent.Medium)
        assertItCollapsesAndThenStays()
    }

    @Test
    fun anExpandedMediumStepSheetWithDismissGuardedCollapsesAndThenStays() = runComposeUiTest {
        showSteps(NativeSheetDetent.Medium, dismissGuarded = { guarded })
        assertItCollapsesAndThenStays()
    }

    @Test
    fun anExpandedMediumStepSheetWithDismissGuardCollapsesAndThenStays() = runComposeUiTest {
        showSteps(NativeSheetDetent.Medium, dismissGuard = { guarded })
        assertItCollapsesAndThenStays()
    }

    private fun ComposeUiTest.assertItCollapsesAndThenStays() {
        onNodeWithTag(BODY).performTouchInput { swipeUp() }
        onNodeWithText("Save").assertIsDisplayed()
        guarded = true
        val before = width()

        startTheGesture()
        assertTrue(width() < before, "Back collapses the sheet, so Material's gesture still runs")
        completeTheGesture()

        onNodeWithText("Save").assertIsNotDisplayed()
        assertEquals(before, width())
        assertTheGestureChangesNothing()
        onNodeWithText("Save").assertIsNotDisplayed()
    }

    @Test
    fun backAsksAPlainDismissGuardAgain() = runComposeUiTest {
        var plain = true
        showSteps(dismissGuard = { plain })
        plain = false
        pressBack()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun backIsRefusedWhileAPlainDismissGuardIsTrue() = runComposeUiTest {
        val plain = true
        showSteps(dismissGuard = { plain })
        pressBack()
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    @Test
    fun earlyBackIsRefusedWhileAPlainDismissGuardIsTrue() = runComposeUiTest {
        val plain = true
        mainClock.autoAdvance = false
        showSteps(dismissGuard = { plain })
        pressBackWhileTheSheetOpens()
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    @Test
    fun earlyBackDismissesOnceAPlainDismissGuardIsReleased() = runComposeUiTest {
        var plain = true
        mainClock.autoAdvance = false
        showSteps(dismissGuard = { plain })
        plain = false
        pressBackWhileTheSheetOpens()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun earlyBackIsRefusedByTheOnlyAnswerOfAPlainDismissGuard() = earlyBackFollowsTheOnlyAnswer(refuses = true)

    @Test
    fun earlyBackDismissesByTheOnlyAnswerOfAPlainDismissGuard() = earlyBackFollowsTheOnlyAnswer(refuses = false)

    /** With two questions the guard could change in between, and a refused hide() looks like a finished one here. */
    private fun earlyBackFollowsTheOnlyAnswer(refuses: Boolean) = runComposeUiTest {
        var asked = 0
        var answer = { true }
        mainClock.autoAdvance = false
        showSteps(dismissGuard = { answer() })
        // Any later question would get the opposite answer.
        answer = { (asked++ == 0) == refuses }
        repeat(3) { mainClock.advanceTimeByFrame() }
        runOnUiThread { back.onBackPressed() }
        val questions = runOnUiThread { asked }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(if (refuses) emptyList() else listOf("request", "dismissed"), events)
        assertEquals(1, questions, "questions for one Back")
    }

    @Test
    fun oneAnswerDecidesABackUntilTheSheetIsGone() = runComposeUiTest {
        hideWithAGuardThatIsBackOn()
        finishHiding()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun anotherBackChangesNothingAboutAnAllowedBack() = runComposeUiTest {
        hideWithAGuardThatIsBackOn()
        val before = asked
        runOnUiThread { back.onBackPressed() }
        assertEquals(before, asked, "the answer is already there")
        finishHiding()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun aTapOutsideChangesNothingAboutAnAllowedBack() = runComposeUiTest {
        hideWithAGuardThatIsBackOn()
        onNodeWithContentDescription("Close sheet").performSemanticsAction(SemanticsActions.OnClick)
        finishHiding()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun aSwipeThatTakesOverTheSheetDoesNotStopAnAllowedBack() = runComposeUiTest {
        hideWithAGuardThatIsBackOn()
        onNodeWithTag(BODY).performTouchInput { swipeUp() }
        finishHiding()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun theCallersDismissalDuringAnAllowedBackIsReportedOnce() = runComposeUiTest {
        hideWithAGuardThatIsBackOn()
        open = false
        finishHiding()
        assertEquals(1, events.count { it == "dismissed" })
        onNodeWithTag(BODY).assertDoesNotExist()
    }

    /** Back is allowed and the sheet is on its way out, but the guard would refuse every later question. */
    private fun ComposeUiTest.hideWithAGuardThatIsBackOn() {
        showSteps(dismissGuard = { asked++; refuse })
        mainClock.autoAdvance = false
        refuse = false
        runOnUiThread { back.onBackPressed() }
        refuse = true
        repeat(4) { mainClock.advanceTimeByFrame() }
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    private fun ComposeUiTest.finishHiding() {
        mainClock.autoAdvance = true
        waitForIdle()
    }

    @Test
    fun earlyBackIsRefusedWhileOnlyDismissGuardedIsLeft() = runComposeUiTest {
        var plain = true
        mainClock.autoAdvance = false
        showSteps(dismissGuarded = { true }, dismissGuard = { plain })
        plain = false
        pressBackWhileTheSheetOpens()
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    @Test
    fun aSheetFollowsTheGestureAgainAfterItsGuardIsReleased() = runComposeUiTest {
        guarded = true
        showSheet(NativeSheetDetent.Large)
        assertTheGestureChangesNothing()
        guarded = false
        assertTheSheetFollowsTheGesture()
        assertEquals(listOf("request"), events)
    }

    @Test
    fun aStepSheetFollowsTheGestureAgainAfterDismissGuardedIsReleased() = runComposeUiTest {
        guarded = true
        showSteps(dismissGuarded = { guarded })
        assertTheGestureChangesNothing()
        guarded = false
        assertTheSheetFollowsTheGesture()
        assertEquals(listOf("request", "dismissed"), events)
    }

    @Test
    fun aStepSheetFollowsTheGestureAgainAfterDismissGuardIsReleased() = runComposeUiTest {
        guarded = true
        showSteps(dismissGuard = { guarded })
        assertTheGestureChangesNothing()
        guarded = false
        assertTheSheetFollowsTheGesture()
        assertEquals(listOf("request", "dismissed"), events)
    }

    // The known limit in the guide. If Material learns to reset its size, change the guide with these tests.

    @Test
    fun aGuardRaisedDuringTheGestureRefusesBackButCanLeaveTheSheetSmaller() = runComposeUiTest {
        showSheet(NativeSheetDetent.Large)
        assertAGuardRaisedDuringTheGestureLeavesItSmaller()
    }

    @Test
    fun dismissGuardedRaisedDuringTheGestureRefusesBackButCanLeaveTheStepSheetSmaller() = runComposeUiTest {
        showSteps(dismissGuarded = { guarded })
        assertAGuardRaisedDuringTheGestureLeavesItSmaller()
    }

    @Test
    fun dismissGuardRaisedDuringTheGestureRefusesBackButCanLeaveTheStepSheetSmaller() = runComposeUiTest {
        showSteps(dismissGuard = { guarded })
        assertAGuardRaisedDuringTheGestureLeavesItSmaller()
    }

    @Test
    fun aSheetLeftSmallerHasItsFullSizeWhenItOpensAgain() = runComposeUiTest {
        showSheet(NativeSheetDetent.Large)
        val before = bounds()
        raiseTheGuardDuringTheGesture()
        assertTrue(width() < before.width, "the sheet is left smaller")

        open = false
        waitForIdle()
        open = true
        assertEquals(before, bounds())
    }

    @Test
    fun aPlainDismissGuardThatBecomesTrueUnseenRefusesBackButCanLeaveTheSheetSmaller() = runComposeUiTest {
        var plain = false
        showSteps(dismissGuard = { plain })
        plain = true
        val before = bounds()
        startTheGesture()
        completeTheGesture()
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(emptyList(), events)
        assertTrue(width() < before.width, "the sheet is left smaller")

        startTheGesture()
        cancelTheGesture()
        assertEquals(before, bounds())
    }

    private fun ComposeUiTest.assertAGuardRaisedDuringTheGestureLeavesItSmaller() {
        val before = bounds()
        raiseTheGuardDuringTheGesture()
        val left = bounds()
        assertTrue(left.width < before.width, "the sheet is left smaller")

        startTheGesture()
        cancelTheGesture()
        assertEquals(left, bounds(), "a cancelled gesture changes nothing while the guard is on")

        guarded = false
        startTheGesture()
        cancelTheGesture()
        assertEquals(before, bounds(), "a cancelled gesture restores the size once the guard is released")
        assertEquals(emptyList(), events)
    }

    private fun ComposeUiTest.raiseTheGuardDuringTheGesture() {
        startTheGesture()
        guarded = true
        waitForIdle()
        completeTheGesture()
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    @Test
    fun aStepsOwnBackHandlerComesBeforeTheGuard() = runComposeUiTest {
        showSteps(dismissGuard = { true }) { BackHandler { events += "step" } }
        pressBack()
        onNodeWithTag(BODY).assertIsDisplayed()
        assertEquals(listOf("step"), events)
    }

    private fun ComposeUiTest.showSheet(detent: NativeSheetDetent, hold: Boolean = false) {
        setContent {
            MaterialTheme {
                if (open) NativeSheet(
                    holdDetent = hold,
                    onDismissRequest = { events += "request" },
                    environment = rememberNativePresentationEnvironment { it() },
                    detent = detent,
                    dismissGuarded = guarded,
                ) { Body() }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.showSteps(
        detent: NativeSheetDetent = NativeSheetDetent.Large,
        dismissGuarded: () -> Boolean = { false },
        dismissGuard: () -> Boolean = { false },
        step: @Composable () -> Unit = {},
    ) {
        setContent {
            MaterialTheme {
                NativeStepSheet(
                    steps = listOf("Lists"),
                    onBackRequested = { events += "back" },
                    onDismissRequest = { events += "request"; NativeDismissResult.Accepted },
                    dismissButtonTitle = null,
                    environment = rememberNativePresentationEnvironment { it() },
                    presentation = NativeStepPresentation.Sheet(detent),
                    dismissGuarded = dismissGuarded(),
                    dismissGuard = dismissGuard,
                    presented = open,
                    onDismissAttempt = { events += "attempt" },
                    onDismissed = { events += "dismissed" },
                ) {
                    step()
                    Body()
                }
            }
        }
        waitForIdle()
    }

    @Composable
    private fun Body() {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.85f).testTag(BODY)) {
            Text("Save", Modifier.align(Alignment.BottomCenter))
        }
    }

    private fun ComposeUiTest.assertTheGestureChangesNothing() {
        val before = bounds()
        startTheGesture()
        val during = bounds()
        completeTheGesture()
        onNodeWithTag(BODY).assertIsDisplayed()
        val widths = listOf(before, during, bounds()).map { it.width }
        assertEquals(List(3) { before.width }, widths, "width before, during and after")
        assertEquals(List(2) { before }, listOf(during, bounds()), "place and size during and after")
        assertEquals(emptyList(), events)
    }

    private fun ComposeUiTest.assertTheSheetFollowsTheGesture() {
        val before = width()
        startTheGesture()
        assertTrue(width() < before, "${width()} is not smaller than $before")
        completeTheGesture()
    }

    private fun ComposeUiTest.width() = bounds().width

    private fun ComposeUiTest.bounds(): Rect {
        waitForIdle()
        return onNodeWithTag(BODY).fetchSemanticsNode().boundsInRoot
    }

    private val back get() = (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher

    private fun ComposeUiTest.startTheGesture() {
        runOnIdle { back.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)) }
        runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(200f, 100f, 1f, BackEventCompat.EDGE_LEFT)) }
        waitForIdle()
    }

    private fun ComposeUiTest.completeTheGesture() = pressBack()

    /** Android runs the progress back to 0 before it reports the cancel, and Material follows that. */
    private fun ComposeUiTest.cancelTheGesture() {
        runOnIdle { back.dispatchOnBackProgressed(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)) }
        runOnIdle { back.dispatchOnBackCancelled() }
        waitForIdle()
    }

    /** The dialog is on screen, but Material counts the sheet as hidden for the first half of its way up. */
    private fun ComposeUiTest.pressBackWhileTheSheetOpens() {
        repeat(3) { mainClock.advanceTimeByFrame() }
        runOnUiThread { back.onBackPressed() }
        mainClock.autoAdvance = true
        waitForIdle()
    }

    private fun ComposeUiTest.pressBack() {
        runOnIdle { back.onBackPressed() }
        waitForIdle()
    }
}
