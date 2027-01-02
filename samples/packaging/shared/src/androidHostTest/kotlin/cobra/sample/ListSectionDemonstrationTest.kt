package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ListSectionDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun gallerySectionsAndRowsWorkEndToEnd() {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }
        fun row(title: String) = compose.onNodeWithText(title).performScrollTo().assertIsDisplayed()

        row("Profile").performClick()
        row("Language").performClick()
        row("Billing").assertIsNotEnabled().performClick()
        row("Weekly digest").assertIsOn().assertIsNotEnabled().performClick()
        row("One hour before each session").assertIsOn().performClick().assertIsOff()
        row("Sign out").performClick()

        compose.onNodeWithText("Section clicks: 3, switch changes: 1").performScrollTo().assertIsDisplayed()
    }
}
