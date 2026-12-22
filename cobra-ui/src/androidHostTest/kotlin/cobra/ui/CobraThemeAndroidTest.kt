package cobra.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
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

    @Test
    fun withoutASuppliedSchemeTheWallpaperColorsAreUsed() = runComposeUiTest {
        var wallpaper: ColorScheme? = null
        var seenColors: CobraColors? = null

        setContent {
            wallpaper = dynamicLightColorScheme(LocalContext.current)
            CobraTheme(darkTheme = false) { seenColors = CobraTheme.colors }
        }
        waitForIdle()

        val expected = mappedColors(wallpaper!!)
        assertEquals(expected.copy(onAccent = contrastingForeground(expected.accent)), seenColors)
    }

    @Test
    fun aSuppliedSchemeGivesEveryColorThroughTheRoleMapping() = runComposeUiTest {
        val light = distinctScheme(firstColor = 0xFF102030)
        val dark = distinctScheme(firstColor = 0xFF405060)
        var lightColors: CobraColors? = null
        var darkColors: CobraColors? = null
        var lightAppearance: CobraAppearance? = null
        var darkAppearance: CobraAppearance? = null

        setContent {
            CobraTheme(androidColorScheme = light, darkTheme = false) {
                lightColors = CobraTheme.colors
                lightAppearance = CobraTheme.appearance
            }
            CobraTheme(androidColorScheme = dark, darkTheme = true) {
                darkColors = CobraTheme.colors
                darkAppearance = CobraTheme.appearance
            }
        }
        waitForIdle()

        assertEquals(mappedColors(light), lightColors)
        assertEquals(mappedColors(dark), darkColors)
        assertFalse(lightAppearance!!.isDark)
        assertTrue(darkAppearance!!.isDark)
    }

    @Test
    fun anAccentReplacesOnlyTheAccentPairOfASuppliedScheme() = runComposeUiTest {
        val scheme = distinctScheme(firstColor = 0xFF102030)
        val darkAccent = Color(0xFF0052CC)
        val lightAccent = Color(0xFFFFE066)
        var withDarkAccent: CobraColors? = null
        var withLightAccent: CobraColors? = null

        setContent {
            CobraTheme(androidColorScheme = scheme, darkTheme = false, accent = darkAccent) {
                withDarkAccent = CobraTheme.colors
            }
            CobraTheme(androidColorScheme = scheme, darkTheme = false, accent = lightAccent) {
                withLightAccent = CobraTheme.colors
            }
        }
        waitForIdle()

        assertEquals(mappedColors(scheme).copy(accent = darkAccent, onAccent = Color.White), withDarkAccent)
        assertEquals(mappedColors(scheme).copy(accent = lightAccent, onAccent = Color.Black), withLightAccent)
    }

    @Test
    fun replacingTheSchemeUpdatesColorsAndKeepsTheContent() = runComposeUiTest {
        val first = distinctScheme(firstColor = 0xFF102030)
        val second = distinctScheme(firstColor = 0xFF405060)
        var scheme by mutableStateOf(first)
        var created = 0
        var seenColors: CobraColors? = null
        var seenRemembered = 0

        setContent {
            CobraTheme(androidColorScheme = scheme, darkTheme = false) {
                seenRemembered = remember { ++created }
                seenColors = CobraTheme.colors
            }
        }
        waitForIdle()
        assertEquals(mappedColors(first), seenColors)

        scheme = second
        waitForIdle()

        assertEquals(mappedColors(second), seenColors)
        assertEquals(1, seenRemembered)
        assertEquals(1, created)
    }

    @Test
    fun aSuppliedSchemeLeavesTheAppsMaterialThemeInPlace() = runComposeUiTest {
        val appColors = distinctScheme(firstColor = 0xFF102030)
        val appTypography = Typography(bodyLarge = TextStyle(fontSize = 21.sp))
        val appShapes = Shapes(medium = RoundedCornerShape(3.dp))
        var seenColors: ColorScheme? = null
        var seenTypography: Typography? = null
        var seenShapes: Shapes? = null
        var seenAccent: Color? = null

        setContent {
            MaterialTheme(colorScheme = appColors, typography = appTypography, shapes = appShapes) {
                CobraTheme(androidColorScheme = appColors, darkTheme = false, applyMaterialTheme = false) {
                    seenColors = MaterialTheme.colorScheme
                    seenTypography = MaterialTheme.typography
                    seenShapes = MaterialTheme.shapes
                    seenAccent = CobraTheme.colors.accent
                }
            }
        }
        waitForIdle()

        assertSame(appColors, seenColors)
        assertSame(appTypography, seenTypography)
        assertSame(appShapes, seenShapes)
        assertEquals(appColors.primary, seenAccent)
    }
}

/** The Android role mapping, written out so that a wrong role in the library fails. */
private fun mappedColors(scheme: ColorScheme) = CobraColors(
    background = scheme.background,
    secondaryBackground = scheme.surfaceContainer,
    tertiaryBackground = scheme.surfaceContainerHigh,
    groupedBackground = scheme.surfaceContainerLow,
    secondaryGroupedBackground = scheme.surface,
    tertiaryGroupedBackground = scheme.surfaceContainerHighest,
    label = scheme.onBackground,
    secondaryLabel = scheme.onSurfaceVariant,
    tertiaryLabel = scheme.onSurfaceVariant.copy(alpha = 0.65f),
    placeholderLabel = scheme.onSurfaceVariant.copy(alpha = 0.55f),
    separator = scheme.outlineVariant,
    opaqueSeparator = scheme.outline,
    fill = scheme.surfaceContainerHighest.copy(alpha = 0.72f),
    secondaryFill = scheme.surfaceContainerHigh.copy(alpha = 0.64f),
    tertiaryFill = scheme.surfaceContainer.copy(alpha = 0.56f),
    quaternaryFill = scheme.surfaceContainerLow.copy(alpha = 0.48f),
    accent = scheme.primary,
    onAccent = scheme.onPrimary,
    destructive = scheme.error,
    onDestructive = scheme.onError,
)

/** A scheme in which no two roles share a color. */
private fun distinctScheme(firstColor: Long): ColorScheme {
    var color = firstColor
    fun next() = Color(color++)
    return ColorScheme(
        primary = next(),
        onPrimary = next(),
        primaryContainer = next(),
        onPrimaryContainer = next(),
        inversePrimary = next(),
        secondary = next(),
        onSecondary = next(),
        secondaryContainer = next(),
        onSecondaryContainer = next(),
        tertiary = next(),
        onTertiary = next(),
        tertiaryContainer = next(),
        onTertiaryContainer = next(),
        background = next(),
        onBackground = next(),
        surface = next(),
        onSurface = next(),
        surfaceVariant = next(),
        onSurfaceVariant = next(),
        surfaceTint = next(),
        inverseSurface = next(),
        inverseOnSurface = next(),
        error = next(),
        onError = next(),
        errorContainer = next(),
        onErrorContainer = next(),
        outline = next(),
        outlineVariant = next(),
        scrim = next(),
        surfaceBright = next(),
        surfaceContainer = next(),
        surfaceContainerHigh = next(),
        surfaceContainerHighest = next(),
        surfaceContainerLow = next(),
        surfaceContainerLowest = next(),
        surfaceDim = next(),
        primaryFixed = next(),
        primaryFixedDim = next(),
        onPrimaryFixed = next(),
        onPrimaryFixedVariant = next(),
        secondaryFixed = next(),
        secondaryFixedDim = next(),
        onSecondaryFixed = next(),
        onSecondaryFixedVariant = next(),
        tertiaryFixed = next(),
        tertiaryFixedDim = next(),
        onTertiaryFixed = next(),
        onTertiaryFixedVariant = next(),
    )
}
