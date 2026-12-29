package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ButtonDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun galleryShowsEveryStateAndOnlyReadyButtonsCountTaps() {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()

        val ready = listOf("Add note", "Save note", "Discard draft", "Delete note", "Save changes",
            "Download the training schedule")
        for (label in ready) tap(label).assertIsEnabled()
        for (label in listOf("Share note", "Send note", "Clear draft", "Erase note")) tap(label).assertIsNotEnabled()
        val busy = mapOf("Load notes" to "Loading", "Sync notes" to "Syncing", "Revert draft" to "Reverting", "Reset notes" to "Resetting")
        for ((label, state) in busy) {
            val config = tap(label).assertIsNotEnabled().fetchSemanticsNode().config
            assertEquals(state, config.getOrNull(SemanticsProperties.StateDescription))
        }
        compose.onNodeWithText("Button taps: ${ready.size}").assertExists()
    }
}
