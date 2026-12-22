package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAccessibilityContrastHigh
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceLevelBase
import platform.UIKit.UIUserInterfaceLevelElevated
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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
}
