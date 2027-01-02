package cobra.ui

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val SHEET_TAG = "native-sheet-under-test"
private const val SHEET_BODY = "Sheet body"

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeSheetTest {

    @Test
    fun holdKeepsExpandedActionVisibleUntilReleased() = exerciseHeight(initiallyHeld = false)

    @Test
    fun heldSheetCanOpenAndReopenAtPartialHeight() = exerciseHeight(initiallyHeld = true)

    @Test
    fun dismissalGuardAloneStillAllowsCollapse() = exerciseHeight(initiallyHeld = false, legacy = true)

    private fun exerciseHeight(initiallyHeld: Boolean, legacy: Boolean = false) = runComposeUiTest {
        var detent by mutableStateOf(NativeSheetDetent.Medium)
        var generation by mutableStateOf(0)
        var held by mutableStateOf(initiallyHeld)
        var dismissals = 0
        setContent {
            MaterialTheme {
                key(generation) {
                    val environment = rememberNativePresentationEnvironment { it() }
                    val body: @androidx.compose.runtime.Composable () -> Unit = {
                        Box(Modifier.fillMaxHeight(0.85f)) {
                            Text("Header $generation")
                            Text("Save", Modifier.align(Alignment.BottomCenter))
                        }
                    }
                    val tag = Modifier.testTag(SHEET_TAG)
                    if (legacy) {
                        NativeSheet({ dismissals++ }, environment, NativeSheetDetent.Medium, held, tag, content = body)
                    } else {
                        NativeSheet(holdDetent = held, onDismissRequest = { dismissals++ },
                            environment = environment, detent = detent, modifier = tag, content = body)
                    }
                }
            }
        }
        val sheet = onNodeWithTag(SHEET_TAG)
        val action = onNodeWithText("Save")
        action.assertIsNotDisplayed()
        if (initiallyHeld) {
            repeat(2) { index ->
                runOnIdle { generation = index }
                onNodeWithText("Header $index").assertIsDisplayed()
                sheet.performTouchInput { swipeUp() }
                action.assertIsNotDisplayed()
                sheet.performTouchInput { swipeDown(startY = height * 0.25f, endY = height * 0.60f, durationMillis = 600) }
                sheet.tapTheSheetScrim()
                pressTheSheetBack()
                onNodeWithText("Header $index").assertIsDisplayed()
                assertEquals(0, dismissals)
            }
            runOnIdle { detent = NativeSheetDetent.Large }
            action.assertIsDisplayed()
            runOnIdle { detent = NativeSheetDetent.Medium }
            onNodeWithText("Header 1").assertIsDisplayed()
            action.assertIsNotDisplayed()
            runOnIdle { held = false }
            waitForIdle()
        }
        sheet.performTouchInput { swipeUp() }
        action.assertIsDisplayed()
        runOnIdle { held = true }
        waitForIdle()
        pressTheSheetBack()
        if (legacy) {
            action.assertIsNotDisplayed()
            pressTheSheetBack()
            onNodeWithText("Header 0").assertIsDisplayed()
            assertEquals(0, dismissals)
            return@runComposeUiTest
        }
        action.assertIsDisplayed()
        sheet.tapTheSheetScrim()
        action.assertIsDisplayed()
        sheet.performTouchInput { swipeDown(startY = height * 0.25f, endY = height * 0.60f, durationMillis = 600) }
        action.assertIsDisplayed()
        assertEquals(0, dismissals)
        runOnIdle { held = false }
        waitForIdle()
        if (initiallyHeld) {
            sheet.performTouchInput { swipeDown(startY = height * 0.25f, endY = height * 0.60f, durationMillis = 600) }
            action.assertIsNotDisplayed()
            onNodeWithText("Header 1").assertIsDisplayed()
            sheet.tapTheSheetScrim()
            waitForIdle()
        } else {
            pressTheSheetBack()
            action.assertIsNotDisplayed()
            pressTheSheetBack()
        }
        assertEquals(1, dismissals)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun aSheetIsAsHighAsItsContentUnlessTheContentFillsTheHeight() = runComposeUiTest {
        var detent by mutableStateOf(NativeSheetDetent.Medium)
        var fills by mutableStateOf(false)
        setContent {
            MaterialTheme {
                key(detent, fills) {
                    NativeSheet(onDismissRequest = {}, detent = detent, modifier = Modifier.testTag(SHEET_TAG)) {
                        Box(if (fills) Modifier.fillMaxSize() else Modifier) { Box(Modifier.size(200.dp)) }
                    }
                }
            }
        }
        for (each in NativeSheetDetent.entries) {
            runOnIdle { detent = each; fills = false }
            val short = sheetPartOfScreen()
            assertTrue(short < 0.5f, "$each: short content gives a sheet of $short of the screen")
            runOnIdle { fills = true }
            val full = sheetPartOfScreen()
            assertTrue(full >= 0.9f, "$each: content that fills the height gives a sheet of $full of the screen")
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun aSheetWithTheHeightOfItsContentHasNoPartialStop() = runComposeUiTest {
        var content by mutableStateOf(120.dp)
        var steps by mutableStateOf(false)
        var dismissals = 0
        setContent {
            MaterialTheme {
                key(content, steps) {
                    val height = NativeSheetContentHeight(showsGrabber = false)
                    val modifier = Modifier.testTag(SHEET_TAG)
                    if (steps) {
                        NativeStepSheet(
                            contentHeight = height, steps = listOf("Step"), onBackRequested = {}, modifier = modifier,
                            onDismissRequest = { dismissals++; NativeDismissResult.Accepted }, dismissButtonTitle = null,
                        ) { Box(Modifier.testTag("content").size(width = 200.dp, height = content)) }
                    } else {
                        NativeSheet(contentHeight = height, onDismissRequest = { dismissals++ }, modifier = modifier) {
                            Box(Modifier.testTag("content").size(width = 200.dp, height = content))
                        }
                    }
                }
            }
        }
        for (each in listOf(false, true)) for (high in listOf(120.dp, 700.dp)) {
            runOnIdle { steps = each; content = high }
            waitForIdle()
            val sheet = onNodeWithTag(SHEET_TAG).getUnclippedBoundsInRoot()
            val place = onNodeWithTag("content").getUnclippedBoundsInRoot()
            val name = "${if (each) "steps" else "sheet"} with $high"
            // Material's handle is 4 dp high with 22 dp above and below it.
            assertEquals(high.value + 48, sheet.height.value, 1f, name)
            assertEquals(onAllNodes(isRoot()).onLast().getUnclippedBoundsInRoot().bottom.value, place.bottom.value, 1f, "$name opens fully")
            onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse)).assertCountEquals(0)
            // Below the handle, which closes the sheet by itself. A sheet with a partial stop would rest there and stay open.
            if (high == 700.dp) {
                val before = dismissals
                onNodeWithTag(SHEET_TAG).performTouchInput { swipeDown(startY = height * 0.25f, endY = height * 0.45f, durationMillis = 600) }
                waitForIdle()
                assertEquals(before + 1, dismissals, "$name closes when it is dragged down")
            }
        }
    }

    private fun ComposeUiTest.sheetPartOfScreen(): Float {
        waitForIdle()
        val screen = Resources.getSystem().displayMetrics.heightPixels
        return onNodeWithTag(SHEET_TAG).fetchSemanticsNode().size.height.toFloat() / screen
    }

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
