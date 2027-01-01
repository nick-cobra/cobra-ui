package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private fun block(name: String, height: Float) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(0f, 0f)
        lineTo(24f, 0f)
        lineTo(24f, height)
        lineTo(0f, height)
        close()
    }
}.build()

/** Fills its square, so that its pixels show the icon's place, size and colour. */
private val Full = NativeIcon("square.fill", block("full", 24f))
private val Half = NativeIcon("circle.fill", block("half", 12f))

private val Scheme = lightColorScheme(
    primary = Color(0xFF102030),
    onPrimary = Color(0xFFF1E2D3),
    secondaryContainer = Color(0xFF203040),
    onSecondaryContainer = Color(0xFFE2D3C4),
    error = Color(0xFF304050),
    onError = Color(0xFFD3C4B5),
    errorContainer = Color(0xFF405060),
    onErrorContainer = Color(0xFFC4B5A6),
    onSurface = Color(0xFF503010),
    surfaceContainer = Color(0xFFF0F0F0),
)

private val ContentColours = mapOf(
    (NativeButtonStyle.Prominent to NativeButtonRole.Normal) to Scheme.onPrimary,
    (NativeButtonStyle.Prominent to NativeButtonRole.Destructive) to Scheme.onError,
    (NativeButtonStyle.Standard to NativeButtonRole.Normal) to Scheme.onSecondaryContainer,
    (NativeButtonStyle.Standard to NativeButtonRole.Destructive) to Scheme.onErrorContainer,
    (NativeButtonStyle.Plain to NativeButtonRole.Normal) to Scheme.primary,
    (NativeButtonStyle.Plain to NativeButtonRole.Destructive) to Scheme.error,
)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeIconAndroidTest {
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        // Clear of the test activity's title bar, which covers the top of the content.
        MaterialTheme(Scheme) { Column(Modifier.padding(top = 100.dp)) { content() } }
    }

    private fun near(a: Color, b: Color) = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue) < 0.02f

    /** For each row of pixels, the longest run of the [colour]. */
    private fun ComposeUiTest.runs(tag: String, colour: Color): List<Int> {
        val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
        return (0 until pixels.height).map { y ->
            var run = 0
            (0 until pixels.width).maxOf { x ->
                run = if (near(pixels[x, y], colour)) run + 1 else 0
                run
            }
        }
    }

    /** No line of the letters in these tests is as long as an icon is wide. */
    private fun ComposeUiTest.iconWidth(tag: String, colour: Color): Int = runs(tag, colour).max()

    private fun ComposeUiTest.iconHeight(tag: String, colour: Color, width: Int): Int = runs(tag, colour).count { it >= width }

    @Test
    fun anIconInAButtonHasTheColourOfItsLabelInEveryStyleAndRole() {
        for ((case, content) in ContentColours) runComposeUiTest {
            setContent {
                Themed {
                    NativeButton("Il", {}, Modifier.testTag("text"), case.first, case.second, icon = Full)
                    NativeIconButton(Full, "Share", {}, Modifier.testTag("icon"), case.first, case.second)
                }
            }
            assertEquals(24, iconWidth("icon", content), "$case, icon only")
            assertEquals(18, iconWidth("text", content), "$case, with a label")
        }
    }

    @Test
    fun aDisabledIconIsDrawnInMaterialsDisabledColour() {
        for (iconOnly in listOf(false, true)) runComposeUiTest {
            setContent {
                Themed {
                    Box(Modifier.testTag("button")) {
                        if (iconOnly) NativeIconButton(Full, "Share", {}, enabled = false) else NativeButton("Il", {}, enabled = false, icon = Full)
                    }
                }
            }
            val pixels = onNodeWithTag("button").captureToImage().toPixelMap()
            val container = pixels[pixels.width / 2, 3]
            // Material draws disabled content with 38 percent of onSurface.
            val expected = Scheme.onSurface.copy(alpha = 0.38f).compositeOver(container)
            assertEquals(if (iconOnly) 24 else 18, iconWidth("button", expected), "iconOnly=$iconOnly")
        }
    }

    @Test
    fun anIconGrowsWithTheTextSize() {
        fun widths(fontScale: Float): List<Int> {
            var seen = emptyList<Int>()
            RuntimeEnvironment.setFontScale(fontScale)
            runComposeUiTest {
                setContent {
                    Themed {
                        NativeButton("Il", {}, Modifier.testTag("text"), icon = Full)
                        NativeIconButton(Full, "Share", {}, Modifier.testTag("icon"))
                        Menu(NativeMenuItem("Il", {}, testTag = "item", icon = Full))
                    }
                }
                val content = Scheme.onSecondaryContainer
                seen = listOf(iconWidth("text", content), iconWidth("icon", content), iconWidth("item", Scheme.onSurface))
            }
            return seen
        }
        assertEquals(listOf(18, 24, 24), widths(1f))
        // Android enlarges large text less than small text.
        assertEquals(listOf(30, 36, 36), widths(2f))
    }

    @Test
    fun anIconButtonIsRoundAndAtLeast48Wide() = runComposeUiTest {
        setContent { Themed { NativeIconButton(Full, "Share", {}, Modifier.testTag("button")) } }
        val pixels = onNodeWithTag("button").captureToImage().toPixelMap()
        assertEquals(48 to 48, pixels.width to pixels.height)
        assertTrue(!near(Scheme.secondaryContainer, pixels[4, 4]), "the corner is outside the circle")
        assertTrue(near(Scheme.secondaryContainer, pixels[24, 3]))
    }

    @Test
    fun whileBusyTheSpinnerReplacesTheIconAndTheSizeStays() {
        for (iconOnly in listOf(false, true)) runComposeUiTest {
            var busy by mutableStateOf(false)
            setContent {
                Themed {
                    if (iconOnly) {
                        NativeIconButton(Full, "Share", {}, Modifier.testTag("button"), busy = busy)
                    } else {
                        NativeButton("Share", {}, Modifier.testTag("button"), busy = busy, icon = Full)
                    }
                }
            }
            val content = Scheme.onSecondaryContainer
            val size = onNodeWithTag("button").fetchSemanticsNode().size
            val width = if (iconOnly) 24 else 18
            assertEquals(width, iconWidth("button", content))
            busy = true
            waitForIdle()
            assertEquals(size, onNodeWithTag("button").fetchSemanticsNode().size, "iconOnly=$iconOnly")
            val pixels = onNodeWithTag("button").captureToImage().toPixelMap()
            val middleOfIcon = pixels[if (iconOnly) 24 else 25, pixels.height / 2]
            assertTrue(near(Scheme.secondaryContainer, middleOfIcon), "iconOnly=$iconOnly: the icon is still drawn")
            assertTrue(iconWidth("button", content) > 0, "iconOnly=$iconOnly: no spinner")
            busy = false
            waitForIdle()
            assertEquals(size, onNodeWithTag("button").fetchSemanticsNode().size, "iconOnly=$iconOnly")
            assertEquals(width, iconWidth("button", content))
        }
    }

    @Test
    fun aScreenReaderReadsOneLabelAndNoIcon() = runComposeUiTest {
        var busy by mutableStateOf(false)
        setContent {
            Themed {
                NativeButton("Send", {}, busy = busy, icon = Full)
                NativeIconButton(Full, "Share", {}, Modifier.testTag("icon"), busy = busy)
                Menu(NativeMenuItem("Print", {}, icon = Full))
            }
        }
        for (step in listOf(false, true)) {
            busy = step
            waitForIdle()
            onAllNodesWithText("Send").assertCountEquals(1)
            onAllNodesWithText("Print").assertCountEquals(1)
            onAllNodes(hasContentDescription("Share"), useUnmergedTree = true).assertCountEquals(1)
            val described = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription), useUnmergedTree = true)
            described.assertCountEquals(1)
            assertEquals(null, onNodeWithTag("icon").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text))
        }
    }

    @Test
    fun aBlankSpokenLabelIsRefused() {
        for (blank in listOf("", "  ")) assertFailsWith<IllegalArgumentException> {
            runComposeUiTest { setContent { Themed { NativeIconButton(Full, blank, {}) } } }
        }
    }

    @Test
    fun aTapOnAnIconButtonCallsItsActionOnlyWhileItIsReady() = runComposeUiTest {
        var calls = 0
        var enabled by mutableStateOf(true)
        setContent { Themed { NativeIconButton(Full, "Share", { calls++ }, Modifier.testTag("button"), enabled = enabled) } }
        onNodeWithTag("button").performClick()
        assertEquals(1, calls)
        enabled = false
        waitForIdle()
        onNodeWithTag("button").performClick()
        assertEquals(1, calls)
    }

    @Composable
    private fun Menu(vararg items: NativeMenuItem) =
        NativeOverflowMenu({ Text("More") }, "Menu", items.toList(), { Text("*", Modifier.testTag("check")) }, expanded = true)

    @Test
    fun aMenuDrawsEachIconInTheColourOfItsText() = runComposeUiTest {
        setContent {
            Themed {
                Menu(
                    NativeMenuItem("Il", {}, id = "a", testTag = "normal", icon = Full),
                    NativeMenuItem("Il", {}, id = "b", testTag = "plain"),
                    NativeMenuItem("Il", {}, id = "c", testTag = "destructive", destructive = true, icon = Full),
                    NativeMenuItem("Il", {}, id = "d", testTag = "disabled", enabled = false, icon = Full),
                    NativeMenuItem("Il", {}, id = "e", testTag = "both", destructive = true, enabled = false, icon = Full),
                )
            }
        }
        val disabled = Scheme.onSurface.copy(alpha = 0.38f).compositeOver(Scheme.surfaceContainer)
        assertEquals(24, iconWidth("normal", Scheme.onSurface))
        assertTrue(iconWidth("plain", Scheme.onSurface) < 10)
        assertEquals(24, iconWidth("destructive", Scheme.error))
        assertEquals(24, iconWidth("disabled", disabled))
        assertEquals(24, iconWidth("both", disabled))
    }

    @Test
    fun theIconComesBeforeTheLabelAndTheCheckStaysAtTheEnd() = runComposeUiTest {
        setContent {
            Themed {
                NativeButton("Send", {}, Modifier.testTag("button"), icon = Full)
                Menu(NativeMenuItem("Print", {}, testTag = "item", selected = true, icon = Full))
            }
        }
        fun bounds(matcher: SemanticsMatcher) = onNode(matcher, useUnmergedTree = true).fetchSemanticsNode().boundsInWindow
        for ((tag, label, colour) in listOf(Triple("button", "Send", Scheme.onSecondaryContainer), Triple("item", "Print", Scheme.onSurface))) {
            val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
            val iconEnd = (0 until pixels.width).last { x -> (0 until pixels.height).count { near(pixels[x, it], colour) } >= 18 }
            assertTrue(bounds(hasTestTag(tag)).left + iconEnd < bounds(hasText(label)).left, "$tag: the icon is not before the label")
        }
        assertTrue(bounds(hasTestTag("check")).left > bounds(hasText("Print")).right, "the check is not at the end")
    }

    @Test
    fun aMenuShowsAnIconThatChangedWhileItWasOpen() = runComposeUiTest {
        var icon by mutableStateOf(Full)
        var expanded by mutableStateOf(true)
        setContent {
            Themed {
                NativeOverflowMenu({ Text("More") }, "Menu", listOf(NativeMenuItem("Il", {}, testTag = "item", icon = icon)), { Text("*") }, expanded = expanded)
            }
        }
        assertEquals(24, iconHeight("item", Scheme.onSurface, width = 24))
        icon = Half
        waitForIdle()
        expanded = false
        waitForIdle()
        onNodeWithText("Il").assertDoesNotExist()
        expanded = true
        waitForIdle()
        assertEquals(12, iconHeight("item", Scheme.onSurface, width = 24))
    }
}
