package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class AdaptiveThemeJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun tapInGallery(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun tapInSheet(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun gallerySwatch(): Color = colorOf(compose.onNodeWithTag("adaptive-accent").performScrollTo())

    private fun sheetSwatch(): Color = colorOf(compose.onNodeWithTag("adaptive-sheet-accent"))

    /** Read beside the swatch's centred sample text. */
    private fun colorOf(swatch: SemanticsNodeInteraction): Color {
        val pixels = swatch.assertIsDisplayed().captureToImage().toPixelMap()
        return pixels[pixels.width / 6, pixels.height / 2]
    }

    private fun customSchemeReachesTheContentAndTheSheet(appearance: String, accent: Color) {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        tapInGallery("Gallery appearance: System")
        if (appearance == "Dark") tapInGallery("Gallery appearance: Light")
        assertNotEquals(accent, gallerySwatch())

        tapInGallery("Material scheme: System")
        assertEquals(accent, gallerySwatch())

        tapInGallery("Open glass step sheet")
        assertEquals(accent, sheetSwatch())
        tapInSheet("Push detail step")
        assertEquals(accent, sheetSwatch())
        tapInSheet("Done")

        tapInGallery("Material scheme: Custom")
        assertNotEquals(accent, gallerySwatch())
    }

    @Test fun aCustomLightSchemeReachesTheContentAndTheOpenStepSheet() =
        customSchemeReachesTheContentAndTheSheet("Light", Color(0xFF9A3F12))

    @Test fun aCustomDarkSchemeReachesTheContentAndTheOpenStepSheet() =
        customSchemeReachesTheContentAndTheSheet("Dark", Color(0xFFFFB68F))

    /** A screen reader keeps its place on the control only while the control keeps its semantics identity. */
    @Test fun changingTheSchemeKeepsTheControl() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        fun control() = compose.onNodeWithText("Material scheme:", substring = true).fetchSemanticsNode().id
        val before = control()

        tapInGallery("Material scheme: System")
        assertEquals(before, control())
        tapInGallery("Material scheme: Custom")
        assertEquals(before, control())
    }

    private fun showGallery(textScale: Float) {
        RuntimeEnvironment.setFontScale(textScale)
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onRoot().assertWidthIsEqualTo(320.dp)
    }

    private fun SemanticsNodeInteraction.textLayout(textScale: Float): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().also { assertEquals(textScale, it.layoutInput.density.fontScale) }
    }

    /** The whole line, also where the layout cuts it off. */
    private fun TextLayoutResult.line(index: Int) =
        Rect(getLineLeft(index), getLineTop(index), getLineRight(index), getLineBottom(index))

    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun everySwatchShowsItsTextOnOneWholeLineAtTheLargestTextSizes() {
        for (scale in LargestTextScales) {
            showGallery(scale)
            val samples = compose.onAllNodesWithText("Aa", useUnmergedTree = true)
            samples.assertCountEquals(7)
            repeat(7) { index ->
                val sample = samples[index].performScrollTo().assertIsDisplayed()
                val text = sample.textLayout(scale)
                assertEquals(1, text.lineCount, "swatch $index has too little width at $scale")

                val place = sample.fetchSemanticsNode().layoutInfo
                val swatch = checkNotNull(place.parentInfo).coordinates
                val line = text.line(0).translate(swatch.localPositionOf(place.coordinates))
                assertTrue(
                    line.left >= 0 && line.top >= 0 && line.right <= swatch.size.width && line.bottom <= swatch.size.height,
                    "swatch $index is ${swatch.size} at $scale and its text is at $line",
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun everyLineOfAWrappedButtonLabelStaysInsideTheButtonsShape() {
        for (scale in LargestTextScales) {
            showGallery(scale)
            val button = compose.onNodeWithText("Open glass step sheet").performScrollTo().fetchSemanticsNode()
            val label = compose.onNodeWithText("Open glass step sheet", useUnmergedTree = true)
            val text = label.textLayout(scale)
            assertTrue(text.lineCount > 1, "the label does not wrap at $scale")

            val place = label.fetchSemanticsNode().layoutInfo
            val offset = button.layoutInfo.coordinates.localPositionOf(place.coordinates)
            val outline = button.config[SemanticsProperties.Shape]
                .createOutline(button.size.toSize(), place.layoutDirection, place.density) as Outline.Rounded
            repeat(text.lineCount) { index ->
                val line = text.line(index).translate(offset)
                for (corner in listOf(line.topLeft, line.topRight, line.bottomLeft, line.bottomRight)) {
                    assertTrue(corner in outline.roundRect, "line $index has a corner at $corner outside ${outline.roundRect} at $scale")
                }
            }
        }
    }

    private companion object {
        /** The largest text size of Android, and a larger one that stands for the largest of iOS. */
        val LargestTextScales = listOf(2f, 3f)
    }
}
