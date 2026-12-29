package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val Labels = listOf("Report", "Complete job")

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ActionGroupDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun theActionsAreSideBySideAtTheDefaultTextSize() = check(stacked = false)

    @Test
    @Config(fontScale = 2f)
    fun theActionsAreStackedAtTheLargestTextSize() = check(stacked = true)

    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun theActionsAreStackedInANarrowWindow() = check(stacked = true)

    @Test
    @Config(qualifiers = "w320dp-h891dp", fontScale = 2f)
    fun theActionsAreStackedAtTheLargestTextSizeInANarrowWindow() = check(stacked = true)

    private fun check(stacked: Boolean) {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }
        for (label in Labels) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Last action: $label").assertExists()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse(layout.didOverflowHeight, label)
            val width = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().size.width
            for (line in 0 until layout.lineCount) {
                assertTrue(layout.getLineRight(line) - layout.getLineLeft(line) <= width + 1, "$label, line $line")
            }
            assertFalse(layout.isLineEllipsized(layout.lineCount - 1), label)
            assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1), label)
        }
        val (report, complete) = Labels.map { compose.onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
        assertEquals(stacked, complete.top >= report.bottom)
        assertEquals(report.width, complete.width)
    }
}
