package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Android renders the caller's top step in one sheet, with the sample's own Back and Close. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@OptIn(ExperimentalTestApi::class)
class StepFlowJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun start() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick().also { compose.waitForIdle() }

    private fun shows(text: String) = compose.onNodeWithText(text).assertIsDisplayed()

    private fun openItems() {
        compose.onNodeWithText("Show step flow").performScrollTo().performClick()
        compose.waitForIdle()
        tap("Open weekend list")
    }

    private fun systemBack() {
        // The sheet is its own window; a confirmation would be a later one.
        compose.runOnUiThread { checkNotNull(ShadowDialog.getLatestDialog()).onBackPressed() }
        compose.waitForIdle()
    }

    private fun closed(count: Int) = compose.onNodeWithText("Step flow closed: $count").performScrollTo().assertIsDisplayed()

    @Test fun pushBackAndCloseStayWithTheCallersStack() {
        start()
        openItems()
        shows("Items")
        tap("Back")
        shows("Choose a list to add to.")
        tap("Open weekend list")
        systemBack()
        shows("Choose a list to add to.")
        tap("Close flow")
        compose.onNodeWithText("Choose a list to add to.").assertDoesNotExist()
        closed(1)
    }

    @Test fun aGuardRefusesBackScrimAndSwipeAndCloseIsUnavailable() {
        start()
        openItems()
        compose.onNodeWithContentDescription("Guard step flow").performClick()
        compose.waitForIdle()

        systemBack()
        compose.onNodeWithTag(STEP_FLOW_SHEET_TAG).performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag(STEP_FLOW_SHEET_TAG).performTouchInput { click(Offset(center.x, 20f)) }
        compose.waitForIdle()

        shows("Items")
        compose.onNodeWithText("Close flow").assertIsNotEnabled()
        compose.onNodeWithText("Back").assertIsNotEnabled()
    }

    @Test fun aDirtyDraftSurvivesEveryDeclinedExitAndCompletesOnceOnDiscard() {
        start()
        openItems()
        compose.onNode(hasSetTextAction()).performTextReplacement("Cones")

        repeat(2) {
            tap("Close flow")
            shows("Discard draft?")
            tap("Keep editing")
            compose.onNodeWithText("Cones").assertIsDisplayed()
        }
        tap("Close flow")
        tap("Discard")

        compose.onNodeWithText("Discard draft?").assertDoesNotExist()
        compose.onNodeWithText("Items").assertDoesNotExist()
        closed(1)
    }

    @Test fun aDirtySwipeHidesOnAndroidThenTheDeclinedChoiceBringsTheDraftBack() {
        start()
        openItems()
        compose.onNode(hasSetTextAction()).performTextReplacement("Cones")

        compose.onNodeWithTag(STEP_FLOW_SHEET_TAG).performTouchInput { swipeDown() }
        compose.waitForIdle()
        shows("Discard draft?")
        tap("Keep editing")

        shows("Items")
        compose.onNodeWithText("Cones").assertIsDisplayed()
    }

    @Test fun pickerStepsKeepTheOldValueOnBackAndCommitOnConfirm() {
        start()
        openItems()
        compose.onNodeWithText("Pick item date").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Wednesday, July 15, 2026").performClick()
        compose.onNodeWithText("Wednesday, July 15, 2026").assertIsSelected()
        tap("Back")
        compose.onNodeWithText("Item date: 2026-07-14").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Pick item date").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Wednesday, July 15, 2026").performClick()
        compose.onNodeWithText("Apply").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Item date: 2026-07-15").performScrollTo().assertIsDisplayed()

        // The test device uses a 12-hour clock, so a typed hour keeps the opening PM.
        compose.onNodeWithText("Pick item time").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("07")
        tap("Back")
        compose.onNodeWithText("Item time: 18:00").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Pick item time").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("07")
        compose.onNodeWithText("Apply").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Item time: 19:00").performScrollTo().assertIsDisplayed()
    }
}
