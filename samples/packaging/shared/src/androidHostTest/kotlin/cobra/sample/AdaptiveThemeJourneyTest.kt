package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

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
}
