package cobra.sample

import android.text.format.DateFormat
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class PackagingPickerJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dateConfirmUpdatesTheOriginalTaskFieldAndCancelKeepsIt() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Choose date").performScrollTo().performClick()
        compose.onNodeWithText("Tuesday, July 21, 2026").performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Task date: 2026-07-21").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Choose date").performClick()
        compose.onNodeWithText("Wednesday, July 22, 2026").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Task date: 2026-07-21").assertIsDisplayed()

        compose.onNodeWithText("Choose date").performClick()
        compose.onNodeWithText("Tuesday, July 21, 2026").assertIsSelected()
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Task date: 2026-07-21").assertIsDisplayed()

        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Task date: 2026-07-21").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun timeConfirmUpdatesTheOriginalTaskFieldAndCancelKeepsIt() {
        var uses24Hour = false
        compose.activityRule.scenario.onActivity { activity ->
            uses24Hour = DateFormat.is24HourFormat(activity)
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Choose time").performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction())[0]
            .performTextReplacement(if (uses24Hour) "19" else "07")
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Task time: 19:00").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Choose time").performClick()
        compose.onAllNodes(hasSetTextAction())[0]
            .performTextReplacement(if (uses24Hour) "20" else "08")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Task time: 19:00").assertIsDisplayed()

        compose.onNodeWithText("Choose time").performClick()
        val reopenedHour = compose.onAllNodes(hasSetTextAction())[0]
            .fetchSemanticsNode().config[SemanticsProperties.EditableText].text.toInt()
        assertEquals(if (uses24Hour) 19 else 7, reopenedHour)
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Task time: 19:00").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Task time: 19:00").performScrollTo().assertIsDisplayed()
    }
}
