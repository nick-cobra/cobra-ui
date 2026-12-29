package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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

    /** Checks line count and swatch bounds only (the pre-existing checks, which miss single-line shortening). */
    private fun SemanticsNodeInteraction.assertSingleLineInsideSwatch(
        textScale: Float,
        label: String,
    ): TextLayoutResult {
        val text = textLayout(textScale)
        assertEquals(1, text.lineCount, "$label has too little width at $textScale")

        val place = fetchSemanticsNode().layoutInfo
        val swatch = checkNotNull(place.parentInfo).coordinates
        val line = text.line(0).translate(swatch.localPositionOf(place.coordinates))
        assertTrue(
            line.left >= 0 && line.top >= 0 && line.right <= swatch.size.width && line.bottom <= swatch.size.height,
            "$label is ${swatch.size} at $textScale and its text is at $line",
        )
        return text
    }

    /** Checks single line, swatch bounds, and deliberate defence-in-depth shortening/overflow guards. */
    private fun SemanticsNodeInteraction.assertSwatchFitsOnOneWholeLine(
        textScale: Float,
        label: String,
    ) {
        val text = assertSingleLineInsideSwatch(textScale, label)
        assertFalse(text.didOverflowHeight, "$label overflows vertically at $textScale")
        assertFalse(text.isLineEllipsized(0), "$label is ellipsized at $textScale")
        assertEquals(
            text.layoutInput.text.length,
            text.getLineEnd(0, visibleEnd = true),
            "$label is shortened at $textScale",
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun everySwatchShowsItsTextOnOneWholeLineAtTheLargestTextSizes() {
        for (scale in LargestTextScales) {
            showGallery(scale)
            val samples = compose.onAllNodesWithText("Aa", useUnmergedTree = true)
            samples.assertCountEquals(7)
            repeat(7) { index ->
                val sample = samples[index].performScrollTo().assertIsDisplayed()
                sample.assertSwatchFitsOnOneWholeLine(scale, "swatch $index")
            }
        }
    }

    /** The custom Material scheme and sheet accent chip exist only on Android, so Android's 2.0 scale applies. */
    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun theGlassStepSheetAccentChipShowsItsTextOnOneWholeLineAtTheLargestAndroidTextSize() {
        showGallery(AndroidLargestTextScale)
        tapInGallery("Material scheme: System")
        tapInGallery("Open glass step sheet")
        compose.onNode(
            hasText("Aa") and hasParent(hasTestTag("adaptive-sheet-accent")),
            useUnmergedTree = true,
        ).assertSwatchFitsOnOneWholeLine(AndroidLargestTextScale, "sheet accent swatch")
    }

    /** Proves the new shortening checks fail where the old line-count and bounds checks still pass. */
    @Test
    @Config(qualifiers = "w320dp-h891dp")
    fun theSwatchCheckFailsWhenTextIsShortenedInsideTheBox() {
        RuntimeEnvironment.setFontScale(AndroidLargestTextScale)
        var overflow by mutableStateOf(TextOverflow.Ellipsis)
        compose.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.testTag("narrow-swatch").width(22.dp).height(44.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Aa",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = overflow,
                    )
                }
            }
        }
        val sample = compose.onNode(
            hasText("Aa") and hasParent(hasTestTag("narrow-swatch")),
            useUnmergedTree = true,
        )
        for (mode in listOf(TextOverflow.Ellipsis, TextOverflow.Clip)) {
            overflow = mode
            compose.waitForIdle()
            sample.assertSingleLineInsideSwatch(AndroidLargestTextScale, "narrow swatch ($mode)")
            assertFailsWith<AssertionError>("expected shortening failure for $mode") {
                sample.assertSwatchFitsOnOneWholeLine(AndroidLargestTextScale, "narrow swatch ($mode)")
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
        const val AndroidLargestTextScale = 2f
        /** The largest text size of Android, and a larger one that stands for the largest of iOS. */
        val LargestTextScales = listOf(AndroidLargestTextScale, 3f)
    }
}
