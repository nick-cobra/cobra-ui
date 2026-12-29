package cobra.ui

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")
private val appType = Typography(bodyLarge = TextStyle(fontSize = 21.sp))
private val appShapes = Shapes(medium = RoundedCornerShape(3.dp))

/** Sheets and pickers that are called without an environment. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class DefaultEnvironmentAndroidTest {
    private class Look(
        val primary: Color,
        val body: TextStyle,
        val shapes: Shapes,
        val accent: Color,
        val cobraType: CobraTypography,
        val spacing: CobraSpacing,
        val isDark: Boolean,
        val store: ViewModelStoreOwner?,
        val lifecycle: LifecycleOwner,
    )

    private var dark by mutableStateOf(false)
    private var primary by mutableStateOf(Color(0xFF008577))
    private var page: Look? = null
    private var sheet: Look? = null

    @Composable
    private fun look() = Look(
        MaterialTheme.colorScheme.primary, MaterialTheme.typography.bodyLarge, MaterialTheme.shapes,
        CobraTheme.colors.accent, CobraTheme.typography, CobraTheme.spacing, CobraTheme.appearance.isDark,
        LocalViewModelStoreOwner.current, LocalLifecycleOwner.current,
    )

    @Composable
    private fun System(content: @Composable () -> Unit) {
        val configuration = Configuration(LocalConfiguration.current).apply {
            uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        CompositionLocalProvider(LocalConfiguration provides configuration, content = content)
    }

    @Composable
    private fun AppMaterial(content: @Composable () -> Unit) {
        val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = primary) else lightColorScheme(primary = primary)
        MaterialTheme(colors, appShapes, appType, content)
    }

    private val themes = mapOf<String, @Composable (@Composable () -> Unit) -> Unit>(
        "MaterialTheme" to { AppMaterial(it) },
        "CobraTheme" to { CobraTheme(accent = primary, content = it) },
        "CobraTheme in a MaterialTheme" to { content ->
            AppMaterial { CobraTheme(accent = primary, applyMaterialTheme = false, content = content) }
        },
        "CobraThemeFromMaterial in a MaterialTheme" to { content ->
            AppMaterial { CobraThemeFromMaterial(content = content) }
        },
    )

    private val surfaces = mapOf<String, @Composable (@Composable () -> Unit) -> Unit>(
        "sheet" to { NativeSheet(onDismissRequest = {}, content = it) },
        "sheet that can hold its height" to { NativeSheet(holdDetent = false, onDismissRequest = {}, content = it) },
        "steps" to { content ->
            NativeStepSheet(
                steps = listOf("step"), onBackRequested = {}, onDismissRequest = { NativeDismissResult.Accepted },
                dismissButtonTitle = "Close",
            ) { content() }
        },
    )

    @Test
    fun contentHasTheThemeAndOwnersAroundTheCall() {
        for ((theme, around) in themes) for ((surface, show) in surfaces) runComposeUiTest {
            dark = false
            sheet = null
            setContent {
                System {
                    around {
                        page = look()
                        show { sheet = look(); Text("content") }
                    }
                }
            }
            onNodeWithText("content").assertExists()
            assertSameLook("$surface in $theme")
            runOnIdle { dark = true; primary = Color(0xFFFF9800) }
            waitForIdle()
            assertSameLook("$surface in $theme, dark and with another colour")
            assertEquals(Color(0xFFFF9800), sheet!!.primary)
            primary = Color(0xFF008577)
        }
    }

    private fun assertSameLook(message: String) {
        val (page, sheet) = page!! to sheet!!
        assertEquals(page.primary, sheet.primary, message)
        assertEquals(page.body, sheet.body, message)
        assertEquals(page.shapes, sheet.shapes, message)
        assertEquals(page.accent, sheet.accent, message)
        assertEquals(page.cobraType, sheet.cobraType, message)
        assertEquals(page.spacing, sheet.spacing, message)
        assertEquals(page.isDark, sheet.isDark, message)
        assertSame(page.store, sheet.store, message)
        assertSame(page.lifecycle, sheet.lifecycle, message)
    }

    @Test
    fun typedTextStaysWhenTheThemeChanges() {
        for ((theme, around) in themes) for ((surface, show) in surfaces) runComposeUiTest {
            dark = false
            primary = Color(0xFF008577)
            var background: Color? = null
            var button: Color? = null
            setContent {
                System {
                    around {
                        show {
                            var text by remember { mutableStateOf("") }
                            background = MaterialTheme.colorScheme.background
                            button = MaterialTheme.colorScheme.primary
                            BasicTextField(text, { text = it }, Modifier.testTag("field"))
                        }
                    }
                }
            }
            onNodeWithTag("field").performTextInput("typed")
            runOnIdle { primary = Color(0xFFFF9800) }
            onNodeWithText("typed").assertExists("$surface in $theme")
            assertEquals(Color(0xFFFF9800), button, "$surface in $theme has the new colour")
            runOnIdle { dark = true }
            onNodeWithText("typed").assertExists("$surface in $theme")
            assertEquals(true, background!!.luminance() < 0.5f, "$surface in $theme is dark")
        }
    }

    @Test
    fun pickersNeedNoEnvironment() {
        runComposeUiTest {
            setContent {
                AppMaterial { NativeDatePickerSheet("Date", LocalDate(2026, 8, 14), labels = labels, onPicked = {}, onDismissRequest = {}) }
            }
            onNodeWithText("Apply").assertExists()
        }
        runComposeUiTest {
            setContent {
                AppMaterial { NativeTimePickerSheet("Time", LocalTime(18, 5), labels = labels, onPicked = {}, onDismissRequest = {}) }
            }
            onNodeWithText("Apply").assertExists()
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w600dp-h891dp")
    fun sheetGetsSpacingForA600DpWindow() {
        val cobraThemes = themes.filterKeys { it != "MaterialTheme" }
        for ((theme, around) in cobraThemes) for ((surface, show) in surfaces) runComposeUiTest {
            dark = false
            sheet = null
            setContent {
                System {
                    around {
                        page = look()
                        show { sheet = look(); Text("content") }
                    }
                }
            }
            onNodeWithText("content").assertExists()
            assertEquals(24.dp, page!!.spacing.screenHorizontal, "$surface in $theme (page)")
            assertEquals(24.dp, sheet!!.spacing.screenHorizontal, "$surface in $theme (sheet)")
            assertEquals(24.dp, sheet!!.spacing.sectionVertical, "$surface in $theme (sheet)")
            assertEquals(16.dp, sheet!!.spacing.listItemHorizontal, "$surface in $theme (sheet)")
        }
    }

    @Test
    fun cobraThemeFromMaterialReachesSheetsWithBrandRolesAndSchemeDerivedDarkness() {
        var nextColor = 0xFF203040L
        fun distinct() = Color(nextColor++)
        val brandLight = ColorScheme(
            primary = distinct(),
            onPrimary = distinct(),
            primaryContainer = distinct(),
            onPrimaryContainer = distinct(),
            inversePrimary = distinct(),
            secondary = distinct(),
            onSecondary = distinct(),
            secondaryContainer = distinct(),
            onSecondaryContainer = distinct(),
            tertiary = distinct(),
            onTertiary = distinct(),
            tertiaryContainer = distinct(),
            onTertiaryContainer = distinct(),
            background = Color(0xFFFFF8F0),
            onBackground = distinct(),
            surface = distinct(),
            onSurface = distinct(),
            surfaceVariant = distinct(),
            onSurfaceVariant = distinct(),
            surfaceTint = distinct(),
            inverseSurface = distinct(),
            inverseOnSurface = distinct(),
            error = distinct(),
            onError = distinct(),
            errorContainer = distinct(),
            onErrorContainer = distinct(),
            outline = distinct(),
            outlineVariant = distinct(),
            scrim = distinct(),
            surfaceBright = distinct(),
            surfaceContainer = distinct(),
            surfaceContainerHigh = distinct(),
            surfaceContainerHighest = distinct(),
            surfaceContainerLow = distinct(),
            surfaceContainerLowest = distinct(),
            surfaceDim = distinct(),
            primaryFixed = distinct(),
            primaryFixedDim = distinct(),
            onPrimaryFixed = distinct(),
            onPrimaryFixedVariant = distinct(),
            secondaryFixed = distinct(),
            secondaryFixedDim = distinct(),
            onSecondaryFixed = distinct(),
            onSecondaryFixedVariant = distinct(),
            tertiaryFixed = distinct(),
            tertiaryFixedDim = distinct(),
            onTertiaryFixed = distinct(),
            onTertiaryFixedVariant = distinct(),
        )
        for ((surface, show) in surfaces) runComposeUiTest {
            dark = true
            var pageColors: CobraColors? = null
            var sheetColors: CobraColors? = null
            var pageScheme: ColorScheme? = null
            var sheetScheme: ColorScheme? = null
            var pageDark: Boolean? = null
            var sheetDark: Boolean? = null
            var sheetShapes: Shapes? = null
            var sheetType: Typography? = null
            setContent {
                System {
                    MaterialTheme(brandLight, appShapes, appType) {
                        CobraThemeFromMaterial {
                            pageColors = CobraTheme.colors
                            pageScheme = MaterialTheme.colorScheme
                            pageDark = CobraTheme.appearance.isDark
                            show {
                                sheetColors = CobraTheme.colors
                                sheetScheme = MaterialTheme.colorScheme
                                sheetDark = CobraTheme.appearance.isDark
                                sheetShapes = MaterialTheme.shapes
                                sheetType = MaterialTheme.typography
                                Text("content")
                            }
                        }
                    }
                }
            }
            onNodeWithText("content").assertExists()
            assertEquals(pageColors, sheetColors, "$surface cobra colors")
            assertEquals(brandLight.primary, sheetColors!!.accent, "$surface brand accent")
            assertEquals(pageScheme, sheetScheme, "$surface full material scheme matches page")
            assertSame(brandLight, sheetScheme, "$surface preserves exact caller material scheme")
            assertEquals(false, pageDark, "$surface page isDark follows light brand scheme under dark system")
            assertEquals(pageDark, sheetDark, "$surface sheet isDark")
            assertSame(appShapes, sheetShapes, "$surface shapes")
            assertSame(appType, sheetType, "$surface typography")
        }
    }
}
