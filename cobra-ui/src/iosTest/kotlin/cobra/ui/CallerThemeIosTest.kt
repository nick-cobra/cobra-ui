package cobra.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIColor
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.systemMinimumLayoutMargins
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

/** The theme of a page, in the content of a sheet. Each is a real Compose root with a window of its own. */
@OptIn(ExperimentalForeignApi::class)
class CallerThemeIosTest {
    private class Look(
        val material: ColorScheme,
        val body: TextStyle,
        val shapes: Shapes,
        val cobra: CobraColors,
        val cobraType: CobraTypography,
        val spacing: CobraSpacing,
        val isDark: Boolean,
        val store: ViewModelStoreOwner?,
        val lifecycle: LifecycleOwner,
        /** Made once for as long as the content is kept. */
        val memory: Any,
    )

    private var primary by mutableStateOf(Color(0xFF008577))
    private val appShapes = Shapes(medium = RoundedCornerShape(3.dp))
    private val appType = Typography(bodyLarge = TextStyle(fontSize = 21.sp))
    private var page: Look? = null
    private var sheet: Look? = null
    private lateinit var pageWindow: ButtonWindow
    private lateinit var sheetWindow: ButtonWindow

    @Composable
    private fun look() = Look(
        MaterialTheme.colorScheme, MaterialTheme.typography.bodyLarge, MaterialTheme.shapes,
        CobraTheme.colors, CobraTheme.typography, CobraTheme.spacing, CobraTheme.appearance.isDark,
        LocalViewModelStoreOwner.current, LocalLifecycleOwner.current, remember { Any() },
    )

    @Composable
    private fun AppMaterial(content: @Composable () -> Unit) {
        val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = primary) else lightColorScheme(primary = primary)
        MaterialTheme(colors, appShapes, appType, content)
    }

    @Test
    fun aMaterialThemeReachesTheSheet() = pageAndSheet({ AppMaterial(it) }) {
        assertEquals(page!!.material, sheet!!.material)
        assertEquals(21.sp, sheet!!.body.fontSize)
        assertSame(appShapes, sheet!!.shapes)
        assertSame(page!!.store, sheet!!.store)
        assertSame(page!!.lifecycle, sheet!!.lifecycle)
        val memory = sheet!!.memory

        primary = Color(0xFFFF9800)
        settleBoth()
        assertEquals(Color(0xFFFF9800), sheet!!.material.primary)

        setStyles(UIUserInterfaceStyle.UIUserInterfaceStyleDark)
        assertDark(true)
        assertSame(memory, sheet!!.memory, "the content was kept")
    }

    @Test
    fun aCobraThemeIsAppliedAgainInTheSheet() = pageAndSheet({ CobraTheme(content = it) }) {
        assertEquals(Color.Green, page!!.cobra.accent)
        assertEquals(Color.Green, sheet!!.cobra.accent)
        assertEquals(Color.Green, sheet!!.material.primary)

        // As UIKit does with the page behind a sheet.
        pageWindow.dimTint(true)
        settleBoth()
        assertNotEquals(Color.Green, page!!.cobra.accent)
        assertNotEquals(Color.Green, page!!.material.primary)
        assertEquals(Color.Green, sheet!!.cobra.accent, "the sheet is not dimmed")
        assertEquals(Color.Green, sheet!!.material.primary, "the sheet is not dimmed")

        val memory = sheet!!.memory
        for (style in listOf(UIUserInterfaceStyle.UIUserInterfaceStyleDark, UIUserInterfaceStyle.UIUserInterfaceStyleLight)) {
            setStyles(style)
            assertDark(style == UIUserInterfaceStyle.UIUserInterfaceStyleDark)
        }
        assertSame(memory, sheet!!.memory, "the content was kept")
    }

    @Test
    fun coloursOfAnOuterCobraThemeAreMadeAgainToo() = pageAndSheet({ content ->
        CobraTheme { CobraTheme(accent = Color.Red, applyMaterialTheme = false, content = content) }
    }) {
        pageWindow.dimTint(true)
        settleBoth()
        assertNotEquals(Color.Green, page!!.material.primary)
        assertEquals(Color.Green, sheet!!.material.primary, "the sheet is not dimmed")
        assertEquals(Color.Red, sheet!!.cobra.accent)
        setStyles(UIUserInterfaceStyle.UIUserInterfaceStyleDark)
        assertDark(true)
    }

    @Test
    fun theContentIsKeptWhenAnAppReplacesTheColoursOfItsCobraTheme() {
        var own by mutableStateOf<ColorScheme?>(null)
        pageAndSheet({ content -> CobraTheme { MaterialTheme(own ?: MaterialTheme.colorScheme, content = content) } }) {
            assertEquals(Color.Green, sheet!!.material.primary)
            val memory = sheet!!.memory
            for (colors in listOf(lightColorScheme(primary = Color.Red), null)) {
                own = colors
                settleBoth()
                assertEquals(colors?.primary ?: Color.Green, sheet!!.material.primary)
                assertSame(memory, sheet!!.memory, "the content was kept")
            }
        }
    }

    @Test
    fun theContentIsKeptWhenAnAppMovesItsPageIntoACobraTheme() {
        var inCobraTheme by mutableStateOf(false)
        pageAndSheet({ content ->
            val moved = remember { movableContentOf { content() } }
            if (inCobraTheme) CobraTheme(content = moved) else AppMaterial(moved)
        }) {
            val memory = sheet!!.memory
            for (cobra in listOf(true, false)) {
                inCobraTheme = cobra
                settleBoth()
                assertEquals(if (cobra) Color.Green else primary, sheet!!.material.primary)
                assertSame(memory, sheet!!.memory, "the content was kept")
            }
        }
    }

    @Test
    fun theArgumentsOfACobraThemeReachTheSheetLive() {
        var dark by mutableStateOf<Boolean?>(true)
        pageAndSheet({ CobraTheme(darkTheme = dark, accent = primary, content = it) }) {
            assertDark(true)
            assertEquals(primary, sheet!!.cobra.accent)
            val memory = sheet!!.memory
            dark = false
            primary = Color(0xFFFF9800)
            settleBoth()
            assertDark(false)
            assertEquals(Color(0xFFFF9800), sheet!!.cobra.accent)
            assertEquals(Color(0xFFFF9800), sheet!!.material.primary)
            assertSame(memory, sheet!!.memory, "the content was kept")
        }
    }

    @Test
    fun aCobraThemeInsideAMaterialThemeLeavesItsColoursInPlace() = pageAndSheet({ content ->
        AppMaterial { CobraTheme(accent = Color.Red, applyMaterialTheme = false, content = content) }
    }) { assertBothThemes() }

    @Test
    fun cobraThemeFromMaterialInsideAMaterialThemeLeavesItsColoursInPlace() = pageAndSheet({ content ->
        AppMaterial { CobraThemeFromMaterial(accent = Color.Red, content = content) }
    }) { assertBothThemes() }

    @Test
    fun aMaterialThemeInsideACobraThemeWins() = pageAndSheet({ content ->
        CobraTheme(accent = Color.Red) { AppMaterial(content) }
    }) { assertBothThemes() }

    @Test
    fun sheetGetsTheSpacingOfItsOwnController() = pageAndSheet(
        theme = { CobraTheme(content = it) },
        pageWidth = 375.0,
        sheetWidth = 820.0,
    ) {
        val pageMargin = pageWindow.window.rootViewController!!.systemMinimumLayoutMargins.useContents { leading }
        val sheetMargin = sheetWindow.window.rootViewController!!.systemMinimumLayoutMargins.useContents { leading }
        assertEquals(16.0, pageMargin, 0.5, "page system margin")
        assertEquals(20.0, sheetMargin, 0.5, "sheet system margin")
        assertEquals(16.dp, page!!.spacing.screenHorizontal, "page spacing")
        assertEquals(20.dp, sheet!!.spacing.screenHorizontal, "sheet spacing")
        assertEquals(page!!.spacing.sectionVertical, sheet!!.spacing.sectionVertical)
        assertEquals(page!!.spacing.listItemHorizontal, sheet!!.spacing.listItemHorizontal)
    }

    private fun assertBothThemes() {
        assertEquals(primary, sheet!!.material.primary)
        assertEquals(21.sp, sheet!!.body.fontSize)
        assertSame(appShapes, sheet!!.shapes)
        assertEquals(Color.Red, sheet!!.cobra.accent)
        setStyles(UIUserInterfaceStyle.UIUserInterfaceStyleDark)
        assertDark(true)
        assertEquals(primary, sheet!!.material.primary)
    }

    private fun assertDark(isDark: Boolean) {
        assertEquals(page!!.cobraType, sheet!!.cobraType)
        assertEquals(isDark, sheet!!.material.background.luminance() < 0.5f, "Material colours")
        // Without a [CobraTheme] around it, its values are defaults, which are light.
        assertEquals(page!!.isDark, sheet!!.isDark, "Cobra appearance")
        assertEquals(page!!.isDark, sheet!!.cobra.background.luminance() < 0.5f, "Cobra colours")
    }

    private fun setStyles(style: UIUserInterfaceStyle) {
        pageWindow.setStyle(style)
        sheetWindow.setStyle(style)
        settleBoth()
    }

    private fun settleBoth() {
        pageWindow.settle()
        sheetWindow.settle()
    }

    private fun pageAndSheet(
        theme: @Composable (@Composable () -> Unit) -> Unit,
        pageWidth: Double = 402.0,
        sheetWidth: Double = 402.0,
        inspect: () -> Unit,
    ) {
        val environment = mutableStateOf<NativePresentationEnvironment?>(null)
        buttonWindow({
            theme {
                page = look()
                environment.value = rememberNativePresentationEnvironment()
            }
        }, tint = UIColor.greenColor, width = pageWidth) {
            pageWindow = this
            val shown = mutableStateOf(environment.value!!)
            buttonWindow({ SheetHost(shown) { sheet = look() } }, tint = UIColor.greenColor, width = sheetWidth) {
                sheetWindow = this
                setStyles(UIUserInterfaceStyle.UIUserInterfaceStyleLight)
                val first = environment.value
                inspect()
                assertSame(first, environment.value, "the environment stays the same")
            }
        }
    }
}
