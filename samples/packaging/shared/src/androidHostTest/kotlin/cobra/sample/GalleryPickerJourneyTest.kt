package cobra.sample

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class GalleryPickerJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun rangeChangeAffectsThePendingCalendarWithoutWritingUntilConfirm() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Date range: 2026").performScrollTo().performClick()
        compose.onNodeWithText("Task date: 2026-07-14").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Choose date").performScrollTo().performClick()
        compose.onNodeWithText("Monday, August 3, 2026").assertIsSelected()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Task date: 2026-07-14").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Choose date").performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Task date: 2026-08-03").performScrollTo().assertIsDisplayed()
    }

    @Test fun aDeviceClockChangeOnResumeDismissesTheOldTimeSessionWithoutCommittingItsDraft() {
        val resolver = compose.activity.contentResolver
        val original = Settings.System.getString(resolver, Settings.System.TIME_12_24)
        try {
            Settings.System.putString(resolver, Settings.System.TIME_12_24, "12")
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContentView(createPackagingView(activity))
            }
            compose.onNodeWithText("Choose time").performScrollTo().performClick()
            compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("08")
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText("Apply").assertIsDisplayed()
            val retainedHour = compose.onAllNodes(hasSetTextAction())[0].fetchSemanticsNode()
                .config[SemanticsProperties.EditableText].text.toInt()
            assertEquals(8, retainedHour)
            compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            Settings.System.putString(resolver, Settings.System.TIME_12_24, "24")
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            compose.onNodeWithText("Apply").assertDoesNotExist()
            compose.onNodeWithText("Task time: 18:00").assertIsDisplayed()
            compose.onNodeWithText("Choose time").performClick()
            val hour = compose.onAllNodes(hasSetTextAction())[0].fetchSemanticsNode()
                .config[SemanticsProperties.EditableText].text.toInt()
            assertEquals(18, hour)
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Task time: 18:00").assertIsDisplayed()
        } finally {
            Settings.System.putString(resolver, Settings.System.TIME_12_24, original)
        }
    }
}
