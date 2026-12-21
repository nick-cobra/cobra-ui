package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CobraThemeAndroidTest {
    @Test
    fun darkLightAndAccentOverridesPropagateToTokensAndMaterialTheme() = runComposeUiTest {
        var lightAppearance: CobraAppearance? = null
        var darkAppearance: CobraAppearance? = null
        var seenAccent: Color? = null
        var seenPrimary: Color? = null
        val customAccent = Color(0xFF0052CC)

        setContent {
            CobraTheme(darkTheme = false, accent = customAccent) {
                lightAppearance = CobraTheme.appearance
                seenAccent = CobraTheme.colors.accent
                seenPrimary = MaterialTheme.colorScheme.primary
            }
            CobraTheme(darkTheme = true) {
                darkAppearance = CobraTheme.appearance
            }
        }
        waitForIdle()

        assertFalse(lightAppearance!!.isDark)
        assertTrue(darkAppearance!!.isDark)
        assertEquals(customAccent, seenAccent)
        assertEquals(customAccent, seenPrimary)
    }

    @Test
    fun applyMaterialThemeFalsePreservesCallersCustomMaterialTheme() = runComposeUiTest {
        val callerPrimary = Color(0xFF123456)
        val adaptiveAccent = Color(0xFFFF6600)
        var seenPrimary: Color? = null
        var seenAccent: Color? = null

        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = callerPrimary)) {
                CobraTheme(darkTheme = false, accent = adaptiveAccent, applyMaterialTheme = false) {
                    seenPrimary = MaterialTheme.colorScheme.primary
                    seenAccent = CobraTheme.colors.accent
                }
            }
        }
        waitForIdle()

        assertEquals(callerPrimary, seenPrimary)
        assertEquals(adaptiveAccent, seenAccent)
    }
}
