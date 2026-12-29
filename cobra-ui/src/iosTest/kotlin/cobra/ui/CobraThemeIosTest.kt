package cobra.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAccessibilityContrastHigh
import platform.UIKit.UIColor
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceLevelBase
import platform.UIKit.UIUserInterfaceLevelElevated
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.systemBlueColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class, ExperimentalTestApi::class)
class CobraThemeIosTest {
    @Test
    fun resolvesDynamicColorsForLightDarkElevatedAndHighContrastTraits() {
        val light = UITraitCollection.traitCollectionWithUserInterfaceStyle(
            UIUserInterfaceStyle.UIUserInterfaceStyleLight,
        )
        val darkBase = UITraitCollection.traitCollectionWithTraitsFromCollections(
            listOf(
                UITraitCollection.traitCollectionWithUserInterfaceStyle(
                    UIUserInterfaceStyle.UIUserInterfaceStyleDark,
                ),
                UITraitCollection.traitCollectionWithUserInterfaceLevel(
                    UIUserInterfaceLevelBase,
                ),
            ),
        )
        val darkElevated = UITraitCollection.traitCollectionWithTraitsFromCollections(
            listOf(
                UITraitCollection.traitCollectionWithUserInterfaceStyle(
                    UIUserInterfaceStyle.UIUserInterfaceStyleDark,
                ),
                UITraitCollection.traitCollectionWithUserInterfaceLevel(
                    UIUserInterfaceLevelElevated,
                ),
            ),
        )
        val highContrast = UITraitCollection.traitCollectionWithTraitsFromCollections(
            listOf(
                light,
                UITraitCollection.traitCollectionWithAccessibilityContrast(UIAccessibilityContrastHigh),
            ),
        )

        val lightState = resolveIosCobraThemeState(light)
        val darkBaseState = resolveIosCobraThemeState(darkBase)
        val darkElevatedState = resolveIosCobraThemeState(darkElevated)
        val highContrastState = resolveIosCobraThemeState(highContrast)

        assertFalse(lightState.appearance.isDark)
        assertTrue(darkBaseState.appearance.isDark)
        assertFalse(darkBaseState.appearance.isElevated)
        assertTrue(darkElevatedState.appearance.isElevated)
        assertTrue(highContrastState.appearance.isHighContrast)
        assertNotEquals(lightState.colors.background, darkBaseState.colors.background)
        assertNotEquals(darkBaseState.colors.background, darkElevatedState.colors.background)
    }

    @Test
    fun anAppsAccentGetsTheMoreReadableForeground() {
        val foregrounds = mapOf(
            Color(0xFFFF9500) to Color.Black,
            Color(0xFF34C759) to Color.Black,
            Color(0xFF6CB2FF) to Color.Black,
            Color(0xFFFFE066) to Color.Black,
            Color(0xFF0052CC) to Color.White,
        )

        val seen = foregrounds.keys.associateWith {
            resolveIosCobraThemeState(UITraitCollection(), accentOverride = it).colors.onAccent
        }

        assertEquals(foregrounds, seen)
    }

    @Test
    fun theSystemBlueAndRedKeepTheirWhiteForeground() {
        val styles = listOf(UIUserInterfaceStyle.UIUserInterfaceStyleLight, UIUserInterfaceStyle.UIUserInterfaceStyleDark)
        for (style in styles) {
            val traits = UITraitCollection.traitCollectionWithUserInterfaceStyle(style)
            for (tint in listOf(null, UIColor.systemBlueColor)) {
                val colors = resolveIosCobraThemeState(traits, tintColor = tint).colors
                assertEquals(Color.White, colors.onAccent, "$style")
                assertEquals(Color.White, colors.onDestructive, "$style")
            }
        }
    }

    @Test
    fun customAccentAndApplyMaterialThemeFalseCoexistWithCallerTheme() = runComposeUiTest {
        val callerPrimary = Color(0xFF123456)
        val brandAccent = Color(0xFF0052CC)
        var seenPrimary: Color? = null
        var seenAccent: Color? = null

        val host = UIViewController(nibName = null, bundle = null)
        setContent {
            CompositionLocalProvider(LocalUIViewController provides host) {
                MaterialTheme(colorScheme = lightColorScheme(primary = callerPrimary)) {
                    CobraTheme(darkTheme = false, accent = brandAccent, applyMaterialTheme = false) {
                        seenPrimary = MaterialTheme.colorScheme.primary
                        seenAccent = CobraTheme.colors.accent
                    }
                }
            }
        }
        waitForIdle()

        assertEquals(callerPrimary, seenPrimary)
        assertEquals(brandAccent, seenAccent)
    }

    @Test
    fun aSuppliedAndroidSchemeChangesNoColorOnIos() = runComposeUiTest {
        val schemes = listOf(
            lightColorScheme(primary = Color(0xFF123456), background = Color(0xFFABCDEF)),
            darkColorScheme(primary = Color(0xFF654321), background = Color(0xFF001122)),
        )
        val accents = listOf(null, Color(0xFFFFE066))
        val appearances = listOf(null, false, true)
        val expected = mutableMapOf<Pair<Boolean?, Color?>, CobraColors>()
        val seen = mutableMapOf<Triple<Int, Boolean?, Color?>, CobraColors>()

        val host = UIViewController(nibName = null, bundle = null)
        setContent {
            CompositionLocalProvider(LocalUIViewController provides host) {
                for (dark in appearances) for (accent in accents) {
                    CobraTheme(darkTheme = dark, accent = accent) {
                        expected[dark to accent] = CobraTheme.colors
                    }
                    schemes.forEachIndexed { index, scheme ->
                        CobraTheme(androidColorScheme = scheme, darkTheme = dark, accent = accent) {
                            seen[Triple(index, dark, accent)] = CobraTheme.colors
                        }
                    }
                }
            }
        }
        waitForIdle()

        assertEquals(appearances.size * accents.size * schemes.size, seen.size)
        for ((case, colors) in seen) assertEquals(expected[case.second to case.third], colors, "$case")
        assertNotEquals(expected[false to null], expected[true to null])
    }

    @Test
    fun cobraThemeFromMaterialKeepsUIKitColorsAndSurroundingMaterialThemeOnIos() {
        val lightMaterial = lightColorScheme(
            primary = Color(0xFF9A3F12),
            secondary = Color(0xFF2E6B5E),
            background = Color(0xFFFFF8F0),
        )
        val customTypography = Typography(bodyLarge = TextStyle(fontSize = 21.sp))
        val customShapes = Shapes(medium = RoundedCornerShape(4.dp))
        val customAccent = Color(0xFF0052CC)

        var expectedDefault: CobraColors? = null
        var seenDefault: CobraColors? = null
        var seenDefaultIsDark: Boolean? = null
        var expectedAccented: CobraColors? = null
        var seenAccented: CobraColors? = null
        var seenMaterialScheme: ColorScheme? = null
        var seenMaterialTypography: Typography? = null
        var seenMaterialShapes: Shapes? = null

        buttonWindow({
            MaterialTheme(colorScheme = lightMaterial, typography = customTypography, shapes = customShapes) {
                CobraTheme(applyMaterialTheme = false) { expectedDefault = CobraTheme.colors }
                CobraThemeFromMaterial {
                    seenDefault = CobraTheme.colors
                    seenDefaultIsDark = CobraTheme.appearance.isDark
                    seenMaterialScheme = MaterialTheme.colorScheme
                    seenMaterialTypography = MaterialTheme.typography
                    seenMaterialShapes = MaterialTheme.shapes
                }
                CobraTheme(accent = customAccent, applyMaterialTheme = false) { expectedAccented = CobraTheme.colors }
                CobraThemeFromMaterial(accent = customAccent) { seenAccented = CobraTheme.colors }
            }
        }) {
            // Default darkTheme = null must follow dark UIKit traits even inside a light MaterialTheme.
            setStyle(UIUserInterfaceStyle.UIUserInterfaceStyleDark)
            assertTrue(seenDefaultIsDark!!, "default call follows dark UIKit trait")
            assertEquals(expectedDefault, seenDefault, "default call resolves dark UIKit colors")
            assertNotEquals(lightMaterial.primary, seenDefault!!.accent)
            assertNotEquals(lightMaterial.background, seenDefault!!.background)
            assertEquals(expectedAccented, seenAccented, "accented default call matches dark UIKit colors")
            assertSame(lightMaterial, seenMaterialScheme)
            assertSame(customTypography, seenMaterialTypography)
            assertSame(customShapes, seenMaterialShapes)

            val darkColors = seenDefault
            setStyle(UIUserInterfaceStyle.UIUserInterfaceStyleLight)
            assertFalse(seenDefaultIsDark!!, "default call follows light UIKit trait")
            assertEquals(expectedDefault, seenDefault, "default call resolves light UIKit colors")
            assertNotEquals(darkColors, seenDefault, "UIKit colors differ between light and dark")
            assertSame(lightMaterial, seenMaterialScheme)
            assertSame(customTypography, seenMaterialTypography)
            assertSame(customShapes, seenMaterialShapes)
        }
    }
}
