package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The space the content keeps free at each side of its actions. */
private const val MARGIN = 16f

/** The clear and confirm actions of the embedded date picker on each platform. One dp is one pixel. */
@OptIn(ExperimentalTestApi::class)
abstract class NativePickerActionsLayoutTest {
    protected abstract val confirm: String

    @Composable
    protected abstract fun Picker(confirm: String, clear: String?, onPicked: (LocalDate) -> Unit)

    /** The two actions in the row they had before they could be stacked, without the calendar. */
    @Composable
    protected abstract fun EarlierRow(confirm: String, clear: String?)

    /** Where the top of [button] is, measured from the edge of [content] that the actions are next to. */
    protected abstract fun top(button: Rect, content: Rect): Float

    @Test
    fun aLongClearLabelLeavesTheConfirmActionItsLine() {
        val clear = "Keep until the end of the season"
        val picked = mutableListOf<LocalDate>()
        show(width = 320, fontScale = 2f, content = { Picker(confirm, clear) { picked += it } }) {
            val confirmBounds = bounds(confirm)
            assertEquals(1, textLayout(confirm).lineCount)
            assertTrue(confirmBounds.width >= 48, "$confirmBounds")
            assertWhole(confirm)
            assertWhole(clear)

            onNodeWithText(confirm).assertIsEnabled().performClick()
            waitForIdle()
            assertEquals(listOf(LocalDate(2026, 8, 14)), picked)
        }
    }

    @Test
    fun actionsThatFitKeepTheirPlaces() {
        for (direction in LayoutDirection.entries) for (clear in listOf("Clear", null)) {
            val labels = listOfNotNull(clear, confirm)
            fun placesIn(actions: @Composable () -> Unit): List<Rect> {
                var places = emptyList<Rect>()
                show(width = 400, direction = direction, content = actions) {
                    val content = content()
                    places = labels.map { bounds(it) }.map { Rect(Offset(it.left - content.left, top(it, content)), it.size) }
                    labels.forEach { assertWhole(it) }
                }
                return places
            }
            val places = placesIn { Picker(confirm, clear) {} }
            assertEquals(placesIn { EarlierRow(confirm, clear) }, places, "$direction, $labels")
            assertEquals(1, places.distinctBy { it.top }.size, "$direction, $labels")
        }
    }

    @Test
    fun actionsAreStackedAtTheEndAsSoonAsTheyDoNotFit() {
        val (clear, confirm) = "Until the season ends" to "Use this date"
        var fits = 0
        show(width = 600, content = { Picker(confirm, clear) {} }) {
            fits = (bounds(clear).width + 8 + bounds(confirm).width + 2 * MARGIN).toInt()
        }
        for (direction in LayoutDirection.entries) for (width in listOf(fits, fits - 1)) {
            show(width, direction = direction, content = { Picker(confirm, clear) {} }) {
                val case = "$direction, $width wide, fits $fits"
                val (first, second) = bounds(clear) to bounds(confirm)
                if (width == fits) assertEquals(first.top, second.top, case) else assertStacked(clear, confirm, direction, case)
                for (label in listOf(clear, confirm)) {
                    assertWhole(label)
                    assertEquals(1, textLayout(label).lineCount, case)
                }
            }
        }
    }

    @Test
    fun labelsWiderThanTheRowEachHaveTheirLineAndAreWhole() {
        val clear = "Keep this player in the team until the end of the season"
        val confirm = "Remove this player from the team after the chosen day"
        for (direction in LayoutDirection.entries) {
            show(width = 320, direction = direction, content = { Picker(confirm, clear) {} }) {
                assertStacked(clear, confirm, direction, "$direction")
                for (label in listOf(clear, confirm)) {
                    assertWhole(label)
                    assertTrue(textLayout(label).lineCount > 1, "$direction: $label")
                }
            }
        }
    }

    private fun show(
        width: Int,
        fontScale: Float = 1f,
        direction: LayoutDirection = LayoutDirection.Ltr,
        content: @Composable () -> Unit,
        test: ComposeUiTest.() -> Unit,
    ) = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalLayoutDirection provides direction) {
                MaterialTheme { Box(Modifier.requiredWidth(width.dp).testTag("content")) { content() } }
            }
        }
        waitForIdle()
        test()
    }

    private fun ComposeUiTest.content(): Rect = onNodeWithTag("content").fetchSemanticsNode().fullBounds

    private fun ComposeUiTest.bounds(label: String): Rect = onNodeWithText(label).fetchSemanticsNode().fullBounds

    private fun ComposeUiTest.textLayout(label: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    /** The button and all of its label are inside the content. */
    private fun ComposeUiTest.assertWhole(label: String) {
        val content = content()
        val text = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
        for (bounds in listOf(bounds(label), text.fullBounds)) {
            assertTrue(bounds.left >= content.left + MARGIN && bounds.right <= content.right - MARGIN, "$label: $bounds in $content")
            assertTrue(bounds.top >= content.top && bounds.bottom <= content.bottom, "$label: $bounds in $content")
        }
        assertEquals(text.fullBounds, text.boundsInRoot, "$label is cut off")
        val layout = textLayout(label)
        assertFalse(layout.didOverflowHeight, label)
        // iOS reports a line that takes the whole width as too wide.
        for (line in 0 until layout.lineCount) assertTrue(layout.getLineRight(line) <= layout.size.width + 1, "$label, line $line")
        assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1), label)
    }

    /** [first] is above [second], and both are at the end edge. */
    private fun ComposeUiTest.assertStacked(first: String, second: String, direction: LayoutDirection, case: String) {
        val content = content()
        assertTrue(bounds(first).bottom <= bounds(second).top, "$case: ${bounds(first)}, ${bounds(second)}")
        for (bounds in listOf(bounds(first), bounds(second))) {
            if (direction == LayoutDirection.Ltr) {
                assertEquals(content.right - MARGIN, bounds.right, case)
            } else {
                assertEquals(content.left + MARGIN, bounds.left, case)
            }
        }
    }

    /** Also the part that is cut off. */
    private val SemanticsNode.fullBounds: Rect get() = Rect(positionInRoot, size.toSize())
}
