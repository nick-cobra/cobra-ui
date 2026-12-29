package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
class SwitchDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun gallerySwitchesChangeOnceAndKeepTheValueOfTheApp() {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }
        fun alone(name: String) = compose.onNodeWithContentDescription(name).performScrollTo().assertIsDisplayed()
        fun row(name: String) = compose.onNodeWithText(name).performScrollTo().assertIsDisplayed()
        alone("Backup").assertIsOn().assertIsNotEnabled().performClick()
        alone("Roaming").assertIsOff().assertIsNotEnabled()
        row("Weekly report").assertIsOn().assertIsNotEnabled().performClick()
        compose.onNodeWithText("Switch changes: 0").assertExists()
        alone("Reminders").assertIsOn().performClick().assertIsOff()
        alone("Sounds").assertIsOff().performClick().assertIsOn()
        alone("Purple").assertIsOn().performClick().assertIsOff()
        row("Show completed tasks").assertIsOff().performClick().assertIsOn()
        alone("Locked").assertIsOff().performClick().assertIsOff()
        compose.onNodeWithText("Switch changes: 5").assertExists()
    }
}
