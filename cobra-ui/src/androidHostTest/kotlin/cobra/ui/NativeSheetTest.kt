package cobra.ui

import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeDown
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SHEET_TAG = "native-sheet-under-test"
private const val SHEET_BODY = "Sheet body"

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeSheetTest {

    @Test
    fun sheetPresentsItsContent() = runComposeUiTest {
        setContent {
            MaterialTheme {
                NativeSheet(environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = {}, modifier = Modifier.testTag(SHEET_TAG)) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
    }

    @Test
    fun anUnguardedSheetReportsASwipeDismissal() = runComposeUiTest {
        var dismissals = 0
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = false,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithTag(SHEET_TAG).performTouchInput { swipeDown() }
        waitForIdle()

        assertEquals(1, dismissals, "an unguarded swipe is a dismissal and must be reported once")
    }

    @Test
    fun aGuardedSheetDoesNotReportASwipeAsADismissal() = runComposeUiTest {
        var dismissals = 0
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = true,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()

        onNodeWithTag(SHEET_TAG).performTouchInput { swipeDown() }
        waitForIdle()

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        assertEquals(0, dismissals, "a guarded sheet must not report a dismissal to its caller")
    }

    @Test
    fun aGuardRaisedWhileTheSheetIsOpenIsStillHonoured() = runComposeUiTest {
        var dismissals = 0
        var guarded by mutableStateOf(false)
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = guarded,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        runOnIdle { guarded = true }
        onNodeWithText(SHEET_BODY).assertIsDisplayed()

        onNodeWithTag(SHEET_TAG).performTouchInput { swipeDown() }
        waitForIdle()

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        assertEquals(
            0,
            dismissals,
            "a guard raised after the sheet opened must still veto the swipe it happens during",
        )
    }

    @Test
    fun aGuardReleasedWhileTheSheetIsOpenLetsTheNextSwipeDismiss() = runComposeUiTest {
        var dismissals = 0
        var guarded by mutableStateOf(true)
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = guarded,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()

        onNodeWithTag(SHEET_TAG).performTouchInput { swipeDown() }
        waitForIdle()
        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        assertEquals(0, dismissals, "the first swipe is guarded and must neither hide nor dismiss")

        runOnIdle { guarded = false }
        onNodeWithText(SHEET_BODY).assertIsDisplayed()

        onNodeWithTag(SHEET_TAG).performTouchInput { swipeDown() }
        waitForIdle()

        onNodeWithText(SHEET_BODY).assertIsNotDisplayed()
        assertEquals(1, dismissals, "once released, the guard must let the next swipe dismiss")
    }

        @Test
    fun anUnguardedScrimTapReportsADismissal() = runComposeUiTest {
        var dismissals = 0
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        onNodeWithTag(SHEET_TAG).tapTheSheetScrim()
        waitForIdle()

        assertEquals(1, dismissals, "the gesture above must reach the sheet's scrim")
    }

    @Test
    fun aGuardedSheetRefusesAScrimTapAsWellAsASwipe() = runComposeUiTest {
        var dismissals = 0
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = true,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        onNodeWithTag(SHEET_TAG).tapTheSheetScrim()
        waitForIdle()

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        assertEquals(0, dismissals, "a guarded sheet must refuse dismissal by scrim as well as by swipe")
    }

        @Test
    fun anUnguardedSystemBackDismissesAndReportsIt() = runComposeUiTest {
        var dismissals = 0
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        pressTheSheetBack()

        onNodeWithText(SHEET_BODY).assertIsNotDisplayed()
        assertEquals(1, dismissals, "the back press above must reach the sheet's own dismissal path")
    }

    @Test
    fun aGuardedSheetRefusesSystemBackAsWellAsASwipe() = runComposeUiTest {
        var dismissals = 0
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = true,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        pressTheSheetBack()

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        assertEquals(0, dismissals, "a guarded sheet must refuse dismissal by system Back as well")
    }

    @Test
    fun aGuardRaisedWhileTheSheetIsOpenRefusesSystemBack() = runComposeUiTest {
        var dismissals = 0
        var guarded by mutableStateOf(false)
        setContent {
            MaterialTheme {
                NativeSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = { dismissals++ },
                    dismissGuarded = guarded,
                    modifier = Modifier.testTag(SHEET_TAG),
                ) {
                    Text(SHEET_BODY)
                }
            }
        }

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        runOnIdle { guarded = true }
        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        pressTheSheetBack()

        onNodeWithText(SHEET_BODY).assertIsDisplayed()
        assertEquals(0, dismissals, "a guard raised after the sheet opened must veto system Back too")
    }

        private fun SemanticsNodeInteraction.tapTheSheetScrim() {
        performTouchInput { click(Offset(center.x, 20f)) }
    }

        private fun ComposeUiTest.pressTheSheetBack() {
        ShadowDialog.getLatestDialog()?.onBackPressed()
        waitForIdle()
    }

    @Test
    fun hostStateChangedWhileTheSheetIsOpenReachesItsContent() = runComposeUiTest {
        var caption by mutableStateOf("before")
        setContent {
            MaterialTheme {
                NativeSheet(environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = {}, modifier = Modifier.testTag(SHEET_TAG)) {
                    Text(caption)
                }
            }
        }

        onNodeWithText("before").assertIsDisplayed()

        runOnIdle { caption = "after" }

        onNodeWithText("after").assertIsDisplayed()
    }

    @Test
    fun aCallbackFiredInsideTheSheetReachesTheHost() = runComposeUiTest {
        var received = 0
        setContent {
            MaterialTheme {
                NativeSheet(environment = rememberNativePresentationEnvironment { it() },
                    onDismissRequest = {}, modifier = Modifier.testTag(SHEET_TAG)) {
                    Text(
                        text = SHEET_BODY,
                        modifier = Modifier.testTag("sheet-body-click").clickable { received++ },
                    )
                }
            }
        }

        onNodeWithTag("sheet-body-click").performClick()

        assertEquals(1, received, "a callback fired inside the sheet must reach the host graph")
    }
}
