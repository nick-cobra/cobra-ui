package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class PackagingMenuJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun menuCommitsSortAndConfirmsOnlyTheExactLocalRemovalAcrossBack() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        openMenu()
        compose.onNodeWithText("Rename workspace").assertIsNotEnabled()
        compose.onNodeWithText("Title").performClick()
        compose.onNodeWithText("Sort: Title").performScrollTo().assertIsDisplayed()
        openMenu()
        compose.onNodeWithTag("sort-title-check", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Manual").performClick()
        compose.onNodeWithText("Sort: Manual").assertIsDisplayed()

        openMenu()
        compose.onNodeWithText("Remove second task").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Second task: present").assertIsDisplayed()
        openMenu()
        compose.onNodeWithText("Remove second task").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Second task: removed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("First task: Sketch onboarding").assertIsDisplayed()
        openMenu()
        compose.onNodeWithText("Remove second task").assertIsNotEnabled()
        compose.onNodeWithText("Title").performClick()

        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Sort: Title").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Second task: removed").performScrollTo().assertIsDisplayed()
    }

    private fun openMenu() {
        compose.onNodeWithText("Native menu").assertHasClickAction().performScrollTo().performClick()
    }
}
