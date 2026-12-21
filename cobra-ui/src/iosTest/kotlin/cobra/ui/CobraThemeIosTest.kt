package cobra.ui

import androidx.compose.material3.MaterialTheme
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
}
