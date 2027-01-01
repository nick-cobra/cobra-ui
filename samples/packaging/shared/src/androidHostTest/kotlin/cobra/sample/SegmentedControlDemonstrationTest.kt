package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SegmentedControlDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun showGallery() = compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }

    private fun show(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()

    @Test fun theControlChoosesTheGallerysAppearanceAndTheDisabledOneChangesNothing() {
        showGallery()
        show("System").assertIsSelected()
        show("Dark").performClick()
        show("Dark").assertIsSelected()
        show("System").assertIsNotSelected()
        compose.onNodeWithText("Gallery appearance: Dark").assertExists()
        show("All").performClick().assertIsNotEnabled().assertIsNotSelected()
        show("Week").assertIsSelected()
        show("Completed").performClick()
        show("Completed").assertIsSelected()
        compose.onNodeWithText("Segment taps: 2").assertExists()
    }

    @Test fun aQuestionHasNoAnswerUntilATapAndAfterItIsCleared() {
        showGallery()
        for (taps in 1..2) {
            for (answer in listOf("Yes", "No")) show(answer).assertIsNotSelected()
            show("No").performClick()
            show("No").assertIsSelected()
            show("Yes").assertIsNotSelected()
            show("Clear answer").performClick()
            compose.onNodeWithText("Segment taps: $taps").assertExists()
        }
        for (answer in listOf("Yes", "No")) show(answer).assertIsNotSelected()
        for (place in listOf("Home", "Away")) show(place).performClick().assertIsNotEnabled().assertIsNotSelected()
        compose.onNodeWithText("Segment taps: 2").assertExists()
    }

    @Test fun eachAnswerIsFoundByItsTagAlsoAfterTheAnswersChange() {
        showGallery()
        val answers = listOf("answer-yes" to "Yes", "answer-no" to "No")
        val others = listOf("answer-maybe" to "Maybe", "answer-yes" to "Sure", "answer-no" to "Sorry")
        for (shown in listOf(answers, others, answers)) {
            for ((tag, label) in shown) {
                compose.onNodeWithTag(tag).performScrollTo().assertTextEquals(label).performClick().assertIsSelected()
            }
            show("Other answers").performClick()
        }
        compose.onNodeWithText("Segment taps: 7").assertExists()
    }

    @Test
    @Config(fontScale = 2f)
    fun labelsAreShownInFullAtTheLargestTextSizeInANarrowWindow() {
        showGallery()
        for (label in listOf("System", "Light", "Dark", "Upcoming", "Completed", "Yes", "No", "Home", "Away")) {
            show(label)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(2f, layout.layoutInput.density.fontScale, label)
            assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1), label)
            assertFalse(layout.didOverflowHeight, label)
            for (line in 0 until layout.lineCount) {
                assertTrue(layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1, "$label, line $line")
            }
        }
    }
}
