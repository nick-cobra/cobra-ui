package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class IconDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun galleryShowsButtonsWithIconsAndEachIsReadOnce() {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }
        fun check(button: SemanticsNodeInteraction, ready: Boolean) {
            button.performScrollTo().assertIsDisplayed()
            if (ready) button.assertIsEnabled() else button.assertIsNotEnabled()
        }
        val ready = listOf("Share", "Send", "Clear", "Delete", "Rename", "Erase")
        for (label in ready + listOf("Export", "Empty", "Submit", "Wipe", "Edit", "Post")) {
            check(compose.onNodeWithText("$label list"), label in ready)
            check(compose.onNodeWithContentDescription(label), label in ready)
        }
    }
}
