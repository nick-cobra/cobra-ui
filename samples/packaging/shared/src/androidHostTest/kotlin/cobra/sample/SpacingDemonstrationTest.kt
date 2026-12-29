package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w600dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpacingDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun galleryShowsAndAppliesTheSpacingValuesInA600DpWindow() {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }

        compose.onNodeWithText("Screen horizontal: 24 dp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Section vertical: 24 dp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("List item horizontal: 16 dp").performScrollTo().assertIsDisplayed()

        val frame = compose.onNodeWithTag("spacing-page-frame").performScrollTo().getUnclippedBoundsInRoot()
        val section1 = compose.onNodeWithTag("spacing-section-1").getUnclippedBoundsInRoot()
        val section2 = compose.onNodeWithTag("spacing-section-2").getUnclippedBoundsInRoot()
        val row = compose.onNodeWithTag("spacing-row-1-1").getUnclippedBoundsInRoot()
        val rowText = compose.onNodeWithTag("spacing-row-1-1-text", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertEquals(24f, (row.left - frame.left).value, 0.5f, "screenHorizontal leading")
        assertEquals(24f, (frame.right - row.right).value, 0.5f, "screenHorizontal trailing")
        assertEquals(24f, (section2.top - section1.bottom).value, 0.5f, "sectionVertical")
        assertEquals(16f, (rowText.left - row.left).value, 0.5f, "listItemHorizontal")
    }
}
