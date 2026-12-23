package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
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

private val Samples = listOf(
    "Large title for club news",
    "Title for the week ahead",
    "Headline for the next session",
    "Body text for the session notes",
    "Secondary text for the details",
    "Caption text for the time and place",
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TypographyDemonstrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun galleryShowsEveryStyle() {
        assertEquals(listOf(32f, 22f, 16f, 16f, 14f, 12f), shownLayouts().map { it.layoutInput.style.fontSize.value })
    }

    @Test
    @Config(fontScale = 2f)
    fun nothingIsCutOffAtTheLargestTextSizeInANarrowWindow() {
        shownLayouts().forEachIndexed { index, layout ->
            val sample = Samples[index]
            assertEquals(2f, layout.layoutInput.density.fontScale, sample)
            assertTrue(layout.lineCount > 1, "$sample does not wrap")
            assertFalse(layout.hasVisualOverflow, sample)
            assertEquals(sample.length, layout.getLineEnd(layout.lineCount - 1), sample)
        }
    }

    private fun shownLayouts(): List<TextLayoutResult> {
        compose.activityRule.scenario.onActivity { it.setContentView(createPackagingView(it)) }
        return Samples.map { sample ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(sample).performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            layouts.single()
        }
    }
}
