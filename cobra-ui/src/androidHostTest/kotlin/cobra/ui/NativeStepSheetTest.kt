package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeDown
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val STEP_SHEET_TAG = "step-sheet-under-test"

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeStepSheetTest {
    private class Caller {
        val steps = mutableStateListOf("Lists")
        var composed by mutableStateOf(true)
        var presented by mutableStateOf(true)
        var guarded by mutableStateOf(false)
        var liveGuard = false
        var confirm by mutableStateOf(false)
        var answer = NativeDismissResult.Accepted
        val events = mutableListOf<String>()
        var chrome: Boolean? = null
    }

    private fun ComposeUiTest.show(caller: Caller) {
        setContent {
            MaterialTheme {
                if (caller.composed) {
                    NativeStepSheet(
                        steps = caller.steps,
                        onBackRequested = { caller.events += "back" },
                        onDismissRequest = { caller.events += "request"; caller.answer },
                        dismissButtonTitle = "Close",
                        environment = rememberNativePresentationEnvironment { it() },
                        dismissGuarded = caller.guarded,
                        confirmBeforeDismiss = caller.confirm,
                        dismissGuard = { caller.liveGuard },
                        onDismissAttempt = { caller.events += "attempt" },
                        presented = caller.presented,
                        onDismissed = { caller.events += "dismissed" },
                        modifier = Modifier.testTag(STEP_SHEET_TAG),
                    ) { step ->
                        caller.chrome = LocalNativeStepSheetChrome.current
                        Text("Step $step")
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.swipe() {
        onNodeWithTag(STEP_SHEET_TAG).performTouchInput { swipeDown() }
        waitForIdle()
    }

    private fun ComposeUiTest.scrim() {
        onNodeWithTag(STEP_SHEET_TAG).performTouchInput { click(Offset(center.x, 20f)) }
        waitForIdle()
    }

    private fun ComposeUiTest.systemBack() {
        ShadowDialog.getLatestDialog()?.onBackPressed()
        waitForIdle()
    }

    @Test
    fun oneSheetRendersTheTopStepInPlace() = runComposeUiTest {
        ShadowDialog.reset()
        val caller = Caller()
        show(caller)
        onNodeWithText("Step Lists").assertIsDisplayed()

        runOnIdle { caller.steps.add("Items") }
        onNodeWithText("Step Items").assertIsDisplayed()
        onNodeWithText("Step Lists").assertDoesNotExist()
        runOnIdle { caller.steps.removeAt(1) }
        onNodeWithText("Step Lists").assertIsDisplayed()

        assertEquals(1, ShadowDialog.getShownDialogs().size)
        assertEquals(emptyList(), caller.events)
    }

    @Test
    fun theLibraryDrawsNoStepBarOnAndroid() = runComposeUiTest {
        val caller = Caller()
        show(caller)

        assertEquals(false, caller.chrome)
        assertFalse(nativeStepSheetHostsSteps)
    }

    @Test
    fun aGuardedSheetRefusesBackScrimAndSwipeWithoutACallback() = runComposeUiTest {
        val caller = Caller().apply { guarded = true }
        show(caller)

        swipe()
        scrim()
        systemBack()

        onNodeWithText("Step Lists").assertIsDisplayed()
        assertEquals(emptyList(), caller.events)
    }

    @Test
    fun aGuardRaisedAndReleasedOnTheOpenSheetTakesEffect() = runComposeUiTest {
        val caller = Caller()
        show(caller)
        runOnIdle { caller.guarded = true }
        swipe()
        assertEquals(emptyList(), caller.events)

        runOnIdle { caller.guarded = false }
        swipe()

        assertEquals(listOf("request", "dismissed"), caller.events)
    }

    @Test
    fun liveDismissGuardVetoesDismissalWithoutRecomposition() = runComposeUiTest {
        val caller = Caller()
        show(caller)

        caller.liveGuard = true
        swipe()
        scrim()
        systemBack()
        onNodeWithText("Step Lists").assertIsDisplayed()
        assertEquals(emptyList(), caller.events)

        caller.liveGuard = false
        swipe()
        assertEquals(listOf("request", "dismissed"), caller.events)
    }

    private fun assertUserDismissal(exit: ComposeUiTest.() -> Unit, answer: NativeDismissResult) = runComposeUiTest {
        val caller = Caller().apply { this.answer = answer }
        caller.steps.add("Items")
        show(caller)

        exit()

        onNodeWithText("Step Items").assertIsNotDisplayed()
        assertEquals(listOf("request", "dismissed"), caller.events)
        runOnIdle { caller.presented = false }
        waitForIdle()
        assertEquals(listOf("request", "dismissed"), caller.events, "a finished sheet completes once")
    }

    @Test
    fun unguardedBackHidesThenAsksOnceEvenWhenAccepted() =
        assertUserDismissal({ systemBack() }, NativeDismissResult.Accepted)

    @Test
    fun unguardedScrimHidesThenAsksOnceEvenWhenRefused() =
        assertUserDismissal({ scrim() }, NativeDismissResult.Refused)

    @Test
    fun unguardedSwipeHidesThenAsksOnceEvenWhenRefused() =
        assertUserDismissal({ swipe() }, NativeDismissResult.Refused)

    @Test
    fun confirmBeforeDismissHasNoEffectOnAndroid() = runComposeUiTest {
        val caller = Caller().apply { confirm = true }
        show(caller)

        swipe()

        assertEquals(listOf("request", "dismissed"), caller.events)
    }

    @Test
    fun presentedFalseHidesAndCompletesOnceThenCanPresentAgain() = runComposeUiTest {
        val caller = Caller()
        show(caller)

        runOnIdle { caller.presented = false }
        waitForIdle()

        onNodeWithText("Step Lists").assertDoesNotExist()
        assertEquals(listOf("dismissed"), caller.events)
        runOnIdle { caller.presented = true }
        waitForIdle()
        onNodeWithText("Step Lists").assertIsDisplayed()
        assertEquals(listOf("dismissed"), caller.events)
    }

    @Test
    fun presentedFalseStillHidesAGuardedSheet() = runComposeUiTest {
        val caller = Caller().apply { guarded = true }
        show(caller)

        runOnIdle { caller.presented = false }
        waitForIdle()

        assertEquals(listOf("dismissed"), caller.events)
    }

    @Test
    fun presentingAgainDuringTheHideCompletesTheOldSheetFirst() = runComposeUiTest {
        val caller = Caller()
        show(caller)
        mainClock.autoAdvance = false

        runOnIdle { caller.presented = false; Snapshot.sendApplyNotifications() }
        mainClock.advanceTimeBy(96)
        assertEquals(emptyList(), caller.events, "the hide is still running")
        runOnIdle { caller.presented = true; Snapshot.sendApplyNotifications() }
        mainClock.advanceTimeBy(64)
        mainClock.autoAdvance = true
        waitForIdle()

        assertEquals(listOf("dismissed"), caller.events)
        onNodeWithText("Step Lists").assertIsDisplayed()
    }

    @Test
    fun aSheetThatWasNeverAskedForReportsNothing() = runComposeUiTest {
        val caller = Caller().apply { presented = false }
        show(caller)

        onNodeWithText("Step Lists").assertDoesNotExist()
        assertEquals(emptyList(), caller.events)
    }

    @Test
    fun disposalCallsNothing() = runComposeUiTest {
        val caller = Caller()
        show(caller)

        runOnIdle { caller.composed = false }
        waitForIdle()

        assertEquals(emptyList(), caller.events)
    }

    @Test
    fun anEmptyStackIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            runComposeUiTest {
                setContent {
                    MaterialTheme {
                        NativeStepSheet(
                            steps = emptyList<String>(),
                            onBackRequested = {},
                            onDismissRequest = { NativeDismissResult.Accepted },
                            dismissButtonTitle = null,
                            environment = rememberNativePresentationEnvironment { it() },
                        ) {}
                    }
                }
                waitForIdle()
            }
        }
    }
}
