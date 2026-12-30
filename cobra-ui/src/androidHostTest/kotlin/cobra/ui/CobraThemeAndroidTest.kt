package cobra.ui

import android.content.res.Configuration
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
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
    fun anAppsAccentGetsTheMoreReadableForeground() = runComposeUiTest {
        val foregrounds = mapOf(
            Color(0xFFFF9500) to Color.Black,
            Color(0xFF34C759) to Color.Black,
            Color(0xFF6CB2FF) to Color.Black,
            Color(0xFFFFE066) to Color.Black,
            Color(0xFF0052CC) to Color.White,
        )
        val seen = mutableMapOf<Color, Color>()

        setContent {
            for (accent in foregrounds.keys) CobraTheme(accent = accent) { seen[accent] = CobraTheme.colors.onAccent }
        }
        waitForIdle()

        assertEquals(foregrounds, seen)
    }

    @Test
    @Config(sdk = [30])
    fun theStandardSchemesKeepTheirForegrounds() = runComposeUiTest {
        val seen = mutableMapOf<Boolean, CobraColors>()

        setContent {
            for (dark in listOf(false, true)) CobraTheme(darkTheme = dark) { seen[dark] = CobraTheme.colors }
        }
        waitForIdle()

        assertEquals(Color.White, seen.getValue(false).onAccent)
        assertEquals(Color.Black, seen.getValue(true).onAccent)
        assertEquals(lightColorScheme().onError, seen.getValue(false).onDestructive)
        assertEquals(darkColorScheme().onError, seen.getValue(true).onDestructive)
    }

    @Test
    fun aPlatformAccentOfMediumBrightnessKeepsItsForegroundInTheColors() {
        val orange = Color(0xFFFF9500)
        val onError = Color(0xFF123456)
        val platformSchemes = listOf(
            lightColorScheme(primary = orange, onError = onError),
            darkColorScheme(primary = orange, onError = onError),
        )

        for (scheme in platformSchemes) {
            val colors = androidCobraColors(scheme, appAccent = null, isAppScheme = false)
            assertEquals(orange, colors.accent)
            assertEquals(Color.White, colors.onAccent)
            assertEquals(onError, colors.onDestructive)
        }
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

    @Test
    fun theTextStylesAreThoseOfTheMaterialThemeAroundTheCall() = runComposeUiTest {
        val first = distinctTypography(FontFamily.Serif, firstSize = 11)
        val second = distinctTypography(FontFamily.Monospace, firstSize = 31)
        val scheme = lightColorScheme()
        var appTypography by mutableStateOf(first)
        val seen = mutableMapOf<String, CobraTypography>()
        var created = 0

        setContent {
            MaterialTheme(typography = appTypography) {
                for (applied in listOf(true, false)) {
                    CobraTheme(applyMaterialTheme = applied) {
                        remember { ++created }
                        seen["platform colours, $applied"] = CobraTheme.typography
                    }
                    CobraTheme(androidColorScheme = scheme, applyMaterialTheme = applied) {
                        remember { ++created }
                        seen["app colours, $applied"] = CobraTheme.typography
                    }
                }
                CobraThemeFromMaterial {
                    remember { ++created }
                    seen["from material"] = CobraTheme.typography
                }
            }
        }
        waitForIdle()
        assertEquals(5, seen.size)
        for ((case, typography) in seen) assertEquals(mappedTypography(first), typography, case)

        appTypography = second
        waitForIdle()

        for ((case, typography) in seen) assertEquals(mappedTypography(second), typography, case)
        assertEquals(5, created)
    }

    @Test
    fun outsideThemeTypographyHasTheExpectedDefaultValues() = runComposeUiTest {
        var outside: CobraTypography? = null
        setContent { outside = CobraTheme.typography }
        waitForIdle()

        val typography = outside!!
        val expected = CobraTypography(
            largeTitle = systemTextStyle(34.sp, 40.57.sp, FontWeight.Normal),
            title = systemTextStyle(22.sp, 26.25.sp, FontWeight.Normal),
            headline = systemTextStyle(17.sp, 20.29.sp, FontWeight.SemiBold),
            body = systemTextStyle(17.sp, 20.29.sp, FontWeight.Normal),
            secondary = systemTextStyle(15.sp, 17.9.sp, FontWeight.Normal),
            caption = systemTextStyle(13.sp, 15.51.sp, FontWeight.Normal),
            title1 = systemTextStyle(28.sp, 33.41.sp, FontWeight.Normal),
            title3 = systemTextStyle(20.sp, 23.87.sp, FontWeight.Normal),
            callout = systemTextStyle(16.sp, 19.09.sp, FontWeight.Normal),
            caption2 = systemTextStyle(11.sp, 13.13.sp, FontWeight.Normal),
        )
        assertEquals(expected, typography)
    }

    @Test
    fun compiled040SixArgConstructorAndCopyRemainBinaryCompatible() {
        val styleClass = TextStyle::class.java
        val sixArgCtor = CobraTypography::class.java.getConstructor(
            styleClass, styleClass, styleClass, styleClass, styleClass, styleClass,
        )
        val sixArgCopy = CobraTypography::class.java.getMethod(
            "copy",
            styleClass, styleClass, styleClass, styleClass, styleClass, styleClass,
        )
        val sixArgCopyDefault = CobraTypography::class.java.getMethod(
            "copy\$default",
            CobraTypography::class.java,
            styleClass, styleClass, styleClass, styleClass, styleClass, styleClass,
            Int::class.javaPrimitiveType,
            Any::class.java,
        )

        val largeTitle = TextStyle(fontSize = 34.sp)
        val title = TextStyle(fontSize = 22.sp)
        val headline = TextStyle(fontSize = 17.sp)
        val body = TextStyle(fontSize = 16.sp)
        val secondary = TextStyle(fontSize = 15.sp)
        val caption = TextStyle(fontSize = 13.sp)
        val legacyCreated = sixArgCtor.newInstance(largeTitle, title, headline, body, secondary, caption)
        assertEquals(title, legacyCreated.title1)
        assertEquals(title, legacyCreated.title3)
        assertEquals(body, legacyCreated.callout)
        assertEquals(caption, legacyCreated.caption2)

        val distinctTitle1 = TextStyle(fontSize = 28.sp)
        val distinctTitle3 = TextStyle(fontSize = 20.sp)
        val distinctCallout = TextStyle(fontSize = 16.5.sp)
        val distinctCaption2 = TextStyle(fontSize = 11.sp)
        val full = legacyCreated.copy(
            title1 = distinctTitle1,
            title3 = distinctTitle3,
            callout = distinctCallout,
            caption2 = distinctCaption2,
        )

        val newBody = TextStyle(fontSize = 18.sp)
        val copiedFull = sixArgCopy.invoke(full, largeTitle, title, headline, newBody, secondary, caption) as CobraTypography
        assertEquals(newBody, copiedFull.body)
        assertEquals(distinctTitle1, copiedFull.title1)
        assertEquals(distinctTitle3, copiedFull.title3)
        assertEquals(distinctCallout, copiedFull.callout)
        assertEquals(distinctCaption2, copiedFull.caption2)

        // Mask bits 0b110111 = keep all args except index 3 (body).
        val copiedDefault = sixArgCopyDefault.invoke(
            null, full, null, null, null, newBody, null, null, 0b110111, null,
        ) as CobraTypography
        assertEquals(largeTitle, copiedDefault.largeTitle)
        assertEquals(newBody, copiedDefault.body)
        assertEquals(distinctTitle1, copiedDefault.title1)
        assertEquals(distinctTitle3, copiedDefault.title3)
        assertEquals(distinctCallout, copiedDefault.callout)
        assertEquals(distinctCaption2, copiedDefault.caption2)
    }

    @Test
    @Config(sdk = [36], fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun largeTextHasTheSizeItHasWithoutTheTheme() = runComposeUiTest {
        val typography = distinctTypography(FontFamily.Serif, firstSize = 11)
        val expected = mutableMapOf<Int, TextLayoutResult>()
        val seen = mutableMapOf<Int, TextLayoutResult>()

        setContent {
            MaterialTheme(typography = typography) {
                Samples(mappedTypography(typography), expected)
                CobraTheme { Samples(CobraTheme.typography, seen) }
            }
        }
        waitForIdle()

        assertEquals(10, seen.size)
        assertEquals(expected.mapValues { it.value.drawnSize() }, seen.mapValues { it.value.drawnSize() })
        for (layout in seen.values) assertEquals(2f, layout.layoutInput.density.fontScale)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w599dp-h891dp-xxhdpi")
    fun spacingMatchesTheTableInANarrowWindow() = runComposeUiTest {
        var inside: CobraSpacing? = null
        var outside: CobraSpacing? = null
        var seenDensity = 0f

        setContent {
            seenDensity = LocalDensity.current.density
            outside = CobraTheme.spacing
            CobraTheme { inside = CobraTheme.spacing }
        }
        waitForIdle()

        assertTrue(seenDensity > 1f, "expected non-unit density, got $seenDensity")
        assertEquals(16.dp, outside!!.screenHorizontal)
        assertEquals(24.dp, outside!!.sectionVertical)
        assertEquals(16.dp, outside!!.listItemHorizontal)
        assertEquals(16.dp, inside!!.screenHorizontal)
        assertEquals(24.dp, inside!!.sectionVertical)
        assertEquals(16.dp, inside!!.listItemHorizontal)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w600dp-h891dp-xxhdpi")
    fun spacingMatchesTheTableInAMediumWindow() = runComposeUiTest {
        var inside: CobraSpacing? = null
        var outside: CobraSpacing? = null
        var seenDensity = 0f

        setContent {
            seenDensity = LocalDensity.current.density
            outside = CobraTheme.spacing
            CobraTheme { inside = CobraTheme.spacing }
        }
        waitForIdle()

        assertTrue(seenDensity > 1f, "expected non-unit density, got $seenDensity")
        assertEquals(16.dp, outside!!.screenHorizontal)
        assertEquals(24.dp, outside!!.sectionVertical)
        assertEquals(16.dp, outside!!.listItemHorizontal)
        assertEquals(24.dp, inside!!.screenHorizontal)
        assertEquals(24.dp, inside!!.sectionVertical)
        assertEquals(16.dp, inside!!.listItemHorizontal)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w599dp-h891dp-xxhdpi", fontScale = 2f)
    fun largeTextDoesNotChangeSpacingInANarrowWindow() = runComposeUiTest {
        var seen: CobraSpacing? = null
        setContent { CobraTheme { seen = CobraTheme.spacing } }
        waitForIdle()

        assertEquals(16.dp, seen!!.screenHorizontal)
        assertEquals(24.dp, seen!!.sectionVertical)
        assertEquals(16.dp, seen!!.listItemHorizontal)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w600dp-h891dp-xxhdpi", fontScale = 2f)
    fun largeTextDoesNotChangeSpacingInAMediumWindow() = runComposeUiTest {
        var seen: CobraSpacing? = null
        setContent { CobraTheme { seen = CobraTheme.spacing } }
        waitForIdle()

        assertEquals(24.dp, seen!!.screenHorizontal)
        assertEquals(24.dp, seen!!.sectionVertical)
        assertEquals(16.dp, seen!!.listItemHorizontal)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w599dp-h891dp-xxhdpi")
    fun screenHorizontalFollowsWindowWidthWithoutRecreatingContent() = runComposeUiTest {
        var widthDp by mutableStateOf(599)
        var created = 0
        var seenRemembered = 0
        var seenSpacing: CobraSpacing? = null
        var seenDensity = 0f

        setContent {
            val base = LocalWindowInfo.current
            val density = LocalDensity.current
            seenDensity = density.density
            val resized = remember(base, density) {
                object : WindowInfo by base {
                    override val containerSize: IntSize
                        get() = with(density) { IntSize(widthDp.dp.roundToPx(), 891.dp.roundToPx()) }
                    override val containerDpSize: DpSize
                        get() = DpSize(widthDp.dp, 891.dp)
                }
            }
            CompositionLocalProvider(LocalWindowInfo provides resized) {
                CobraTheme {
                    seenRemembered = remember { ++created }
                    seenSpacing = CobraTheme.spacing
                }
            }
        }
        waitForIdle()
        assertTrue(seenDensity > 1f, "expected non-unit density, got $seenDensity")
        assertEquals(16.dp, seenSpacing!!.screenHorizontal)

        widthDp = 600
        waitForIdle()
        assertEquals(24.dp, seenSpacing!!.screenHorizontal)

        widthDp = 599
        waitForIdle()
        assertEquals(16.dp, seenSpacing!!.screenHorizontal)
        assertEquals(1, seenRemembered)
        assertEquals(1, created)
    }

    @Test
    fun cobraThemeFromMaterialMatchesThreeArgCallPreservesMaterialAndUpdatesLive() = runComposeUiTest {
        val first = distinctScheme(firstColor = 0xFF8899AA).copy(background = Color(0xFFFDF8F4))
        val second = distinctScheme(firstColor = 0xFF223344).copy(background = Color(0xFF1A1410))
        val appTypography = Typography(bodyLarge = TextStyle(fontSize = 21.sp))
        val appShapes = Shapes(medium = RoundedCornerShape(3.dp))
        val customAccent = Color(0xFF0052CC)
        var scheme by mutableStateOf(first)
        var created = 0
        var seenRemembered = 0
        var seenCobra: CobraColors? = null
        var expectedCobra: CobraColors? = null
        var seenAccented: CobraColors? = null
        var expectedAccented: CobraColors? = null
        var seenScheme: ColorScheme? = null
        var seenTypography: Typography? = null
        var seenShapes: Shapes? = null

        setContent {
            MaterialTheme(colorScheme = scheme, typography = appTypography, shapes = appShapes) {
                CobraThemeFromMaterial {
                    seenRemembered = remember { ++created }
                    seenCobra = CobraTheme.colors
                    seenScheme = MaterialTheme.colorScheme
                    seenTypography = MaterialTheme.typography
                    seenShapes = MaterialTheme.shapes
                }
                CobraTheme(androidColorScheme = scheme, applyMaterialTheme = false) {
                    expectedCobra = CobraTheme.colors
                }
                CobraThemeFromMaterial(accent = customAccent) {
                    seenAccented = CobraTheme.colors
                }
                CobraTheme(androidColorScheme = scheme, accent = customAccent, applyMaterialTheme = false) {
                    expectedAccented = CobraTheme.colors
                }
            }
        }
        waitForIdle()

        assertEquals(expectedCobra, seenCobra)
        assertEquals(expectedAccented, seenAccented)
        assertSame(first, seenScheme)
        assertSame(appTypography, seenTypography)
        assertSame(appShapes, seenShapes)

        scheme = second
        waitForIdle()

        assertEquals(expectedCobra, seenCobra)
        assertEquals(expectedAccented, seenAccented)
        assertSame(second, seenScheme)
        assertSame(appTypography, seenTypography)
        assertSame(appShapes, seenShapes)
        assertEquals(1, seenRemembered)
        assertEquals(1, created)
    }

    @Test
    fun cobraThemeFromMaterialDerivesIsDarkFromSchemeLuminanceAndHonorsExplicitOverride() = runComposeUiTest {
        // Linear sRGB grays bracketing the exact 0.5 luminance cutoff: < 0.5 is dark, >= 0.5 is light.
        val justBelowHalf = Color(0.499f, 0.499f, 0.499f, colorSpace = ColorSpaces.LinearSrgb)
        val exactlyHalf = Color(0.5f, 0.5f, 0.5f, colorSpace = ColorSpaces.LinearSrgb)
        val justAboveHalf = Color(0.501f, 0.501f, 0.501f, colorSpace = ColorSpaces.LinearSrgb)
        assertTrue(justBelowHalf.luminance() in 0.495f..0.4999f, "justBelowHalf=${justBelowHalf.luminance()}")
        assertEquals(0.5f, exactlyHalf.luminance(), "exactlyHalf=${exactlyHalf.luminance()}")
        assertTrue(justAboveHalf.luminance() in 0.5001f..0.505f, "justAboveHalf=${justAboveHalf.luminance()}")

        val belowScheme = distinctScheme(firstColor = 0xFF102030).copy(background = justBelowHalf)
        val exactScheme = distinctScheme(firstColor = 0xFF556677).copy(background = exactlyHalf)
        val aboveScheme = distinctScheme(firstColor = 0xFF8899AA).copy(background = justAboveHalf)
        var systemNight by mutableStateOf(true)
        var exactAutoDark: Boolean? = null
        var exactForcedDark: Boolean? = null
        var aboveAutoDark: Boolean? = null
        var aboveForcedDark: Boolean? = null
        var belowAutoDark: Boolean? = null
        var belowForcedLight: Boolean? = null

        setContent {
            val config = Configuration(LocalConfiguration.current).apply {
                uiMode = if (systemNight) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            CompositionLocalProvider(LocalConfiguration provides config) {
                MaterialTheme(colorScheme = exactScheme) {
                    CobraThemeFromMaterial { exactAutoDark = CobraTheme.appearance.isDark }
                    CobraThemeFromMaterial(darkTheme = true) { exactForcedDark = CobraTheme.appearance.isDark }
                }
                MaterialTheme(colorScheme = aboveScheme) {
                    CobraThemeFromMaterial { aboveAutoDark = CobraTheme.appearance.isDark }
                    CobraThemeFromMaterial(darkTheme = true) { aboveForcedDark = CobraTheme.appearance.isDark }
                }
                MaterialTheme(colorScheme = belowScheme) {
                    CobraThemeFromMaterial { belowAutoDark = CobraTheme.appearance.isDark }
                    CobraThemeFromMaterial(darkTheme = false) { belowForcedLight = CobraTheme.appearance.isDark }
                }
            }
        }
        waitForIdle()

        // System is dark, but backgrounds at and just above 0.5 luminance give isDark = false; explicit true wins.
        assertFalse(exactAutoDark!!, "luminance == 0.5 under dark system must be light")
        assertTrue(exactForcedDark!!, "explicit darkTheme = true over luminance == 0.5 scheme")
        assertFalse(aboveAutoDark!!, "luminance just above 0.5 under dark system must be light")
        assertTrue(aboveForcedDark!!, "explicit darkTheme = true over light scheme")

        systemNight = false
        waitForIdle()

        // System is light, but background just below 0.5 luminance gives isDark = true; explicit false wins.
        assertTrue(belowAutoDark!!, "luminance just below 0.5 under light system must be dark")
        assertFalse(belowForcedLight!!, "explicit darkTheme = false over dark scheme")
    }
}

@Composable
private fun Samples(typography: CobraTypography, layouts: MutableMap<Int, TextLayoutResult>) {
    val styles = typography.run {
        listOf(largeTitle, title1, title, title3, headline, body, callout, secondary, caption, caption2)
    }
    styles.forEachIndexed { index, style ->
        Text("Sample", style = style, onTextLayout = { layouts[index] = it })
    }
}

/** The font size in pixels, and the measured size of the text. */
private fun TextLayoutResult.drawnSize() = with(layoutInput.density) { layoutInput.style.fontSize.toPx() } to size

/** The Android role mapping, written out so that a wrong role in the library fails. */
private fun mappedTypography(typography: Typography) = CobraTypography(
    largeTitle = typography.headlineLarge,
    title = typography.titleLarge,
    headline = typography.titleMedium,
    body = typography.bodyLarge,
    secondary = typography.bodyMedium,
    caption = typography.bodySmall,
    title1 = typography.headlineMedium,
    title3 = typography.titleLarge,
    callout = typography.bodyLarge,
    caption2 = typography.labelSmall,
)

/** Text styles in which no two roles are alike. */
private fun distinctTypography(family: FontFamily, firstSize: Int): Typography {
    var size = firstSize
    fun next() = TextStyle(
        color = Color(0xFF000000 + size),
        fontSize = size.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = family,
        letterSpacing = (size / 100f).sp,
        lineHeight = (size++ + 7).sp,
    )
    return Typography(
        displayLarge = next(),
        displayMedium = next(),
        displaySmall = next(),
        headlineLarge = next(),
        headlineMedium = next(),
        headlineSmall = next(),
        titleLarge = next(),
        titleMedium = next(),
        titleSmall = next(),
        bodyLarge = next(),
        bodyMedium = next(),
        bodySmall = next(),
        labelLarge = next(),
        labelMedium = next(),
        labelSmall = next(),
    )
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
