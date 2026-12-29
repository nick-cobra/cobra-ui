package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a parent learns by asking for the button's size, against the size the mounted `UIButton` has. */
class NativeButtonMeasuringTest {
    private val labels = listOf("Save", "Save changes")

    @Test
    fun aRowOfMinimumHeightGivesBothButtonsTheHeightOfTheTaller() {
        for (textSize in TestTextSize.entries) for (label in labels) {
            var row = IntSize.Zero
            buttonWindow({
                Row(Modifier.width(320.dp).height(IntrinsicSize.Min).onSizeChanged { row = it }) {
                    TestButton("OK", Modifier.width(160.dp).fillMaxHeight())
                    TestButton(label, Modifier.width(160.dp).fillMaxHeight())
                }
            }, textSize) {
                val case = "$label at $textSize"
                val tallest = button(label)
                assertEquals(button("OK").heightInPoints, tallest.heightInPoints, 0.01, case)
                assertTrue(row.height > 0, case)
                assertTrue(tallest.heightInPoints >= 44.0, "$case: ${tallest.heightInPoints}")
                assertEquals(160.0, tallest.widthInPoints, 0.4, case)
                buttons.forEach { it.assertLabelFits(case) }
            }
        }
    }

    @Test
    fun aColumnOfMaximumWidthIsAsWideAsItsWidestButton() {
        for (textSize in TestTextSize.entries) for (label in labels) {
            val natural = mutableMapOf<String, Int>()
            var column = 0
            buttonWindow({
                Column {
                    for (each in listOf("OK", label)) TestButton(each, Modifier.onSizeChanged { natural[each] = it.width })
                    Column(Modifier.width(IntrinsicSize.Max).onSizeChanged { column = it.width }) {
                        for (each in listOf("OK", label)) TestButton(each, Modifier.fillMaxWidth())
                    }
                }
            }, textSize) {
                val case = "$label at $textSize"
                assertEquals(natural.getValue(label), column, case)
                assertTrue(column > natural.getValue("OK"), case)
                assertEquals(1, buttons.distinctBy { it.heightInPoints }.size, "$case: a label broke its line")
                buttons.forEach { it.assertLabelFits(case) }
            }
        }
    }

    @Test
    fun theReportedHeightForAWidthIsTheHeightAtThatWidth() {
        for (textSize in TestTextSize.entries) for (label in labels) for (width in listOf(160, 220, 300)) {
            val asked = Asked()
            buttonWindow({ Asking(asked, width) { TestButton(label) } }, textSize) {
                asked.assertMatches(button(label).heightInPoints, "$label at $textSize, $width wide")
                button(label).assertLabelFits("$label at $textSize, $width wide")
            }
        }
    }

    @Test
    fun aChangedLabelIsReportedAndUsed() {
        for (textSize in TestTextSize.entries) for ((from, to) in listOf(labels, labels.reversed())) {
            var label by mutableStateOf(from)
            val asked = Asked()
            buttonWindow({ Asking(asked, 160) { TestButton(label) } }, textSize) {
                val before = asked.copy()
                label = to
                settle()
                val case = "$from to $to at $textSize"
                asked.assertMatches(button(to).heightInPoints, case)
                assertEquals(to == "Save changes", asked.maxWidth > before.maxWidth, case)
                button(to).assertLabelFits(case)
            }
        }
    }

    @Test
    fun aChangedTextSizeIsReportedAndUsed() {
        for (label in labels) {
            val asked = Asked()
            buttonWindow({ Asking(asked, 160) { TestButton(label) } }, TestTextSize.Default) {
                val before = asked.copy()
                setTextSize(TestTextSize.Largest)
                asked.assertMatches(button(label).heightInPoints, "$label, larger")
                assertTrue(asked.minHeight > before.minHeight, "$label: $before then $asked")
                assertTrue(asked.maxWidth > before.maxWidth, "$label: $before then $asked")
                button(label).assertLabelFits("$label, larger")
                setTextSize(TestTextSize.Default)
                assertEquals(before, asked, "$label, back to the default size")
                asked.assertMatches(button(label).heightInPoints, "$label, back to the default size")
            }
        }
    }

    /** Long words of equal width, one to a line, reach further into the corners than any other label. */
    @Test
    fun everyLineOfALongLabelIsClearOfTheRoundCorners() {
        for (style in NativeButtonStyle.entries) for ((textSize, letters) in listOf(TestTextSize.Default to 20, TestTextSize.Largest to 6)) {
            val word = "H".repeat(letters)
            for (lines in 2..5) {
                val label = List(lines) { word }.joinToString(" ")
                var busy by mutableStateOf(false)
                buttonWindow({ NativeButton(label, {}, Modifier.width(300.dp), style, busy = busy) }, textSize) {
                    val case = "$style, $lines lines at $textSize"
                    val button = buttons.single()
                    val height = button.heightInPoints
                    button.assertLabelFits(case)
                    assertTrue(button.titleLabel!!.widthInPoints > 220, "$case: ${button.titleLabel!!.widthInPoints}")
                    assertEquals(lines.toDouble(), (height - 14) / button.titleLabel!!.font.lineHeight, 0.4, case)
                    button.assertLinesClearTheCorners(case)
                    val radius = button.layer.cornerRadius
                    busy = true
                    settle()
                    assertEquals(radius, button.layer.cornerRadius, 0.01, "$case, busy")
                    assertEquals(height, button.heightInPoints, 0.01, "$case, busy")
                }
            }
        }
    }

    /** iOS 26 and later round a button of one line completely. */
    @Test
    fun aGlassButtonIsACapsuleOnOneLineAndKeepsThoseCornersWhenItIsTaller() {
        if (!isIos26OrLater()) return
        var label by mutableStateOf("Save")
        buttonWindow({ TestButton(label, Modifier.width(160.dp)) }) {
            fun radius() = buttons.single().layer.cornerRadius
            fun check(expected: Double, case: String) {
                settle()
                assertEquals(expected, radius(), 0.5, case)
            }
            check(22.0, "one line")
            label = "Send this note to everyone"
            check(22.0, "two lines")
            setTextSize(TestTextSize.Largest)
            val oneLine = buttons.single().titleLabel!!.font.lineHeight + 14
            check(oneLine / 2, "larger")
            label = "Save"
            check(oneLine / 2, "one line again, larger")
            setTextSize(TestTextSize.Default)
            check(22.0, "one line again")
        }
    }

    /** A lazy list composes its rows while it measures them, so the label must be known by then. */
    @Test
    fun aRowInALazyListHasItsHeightFromTheStart() {
        val heights = mutableListOf<Int>()
        var density = 1f
        buttonWindow({
            density = LocalDensity.current.density
            LazyColumn {
                item {
                    TestButton("Save changes", Modifier.width(100.dp).onSizeChanged { heights += it.height })
                }
            }
        }, TestTextSize.Default) {
            assertTrue(heights.last() / density > 44f, "the label wraps: $heights")
            assertEquals(1, heights.distinct().size, "$heights")
            assertEquals(heights.last() / density.toDouble(), button("Save changes").heightInPoints, 0.5)
        }
    }
}

internal data class Asked(
    var minHeight: Int = 0,
    var maxHeight: Int = 0,
    var maxWidth: Int = 0,
    var laidOut: IntSize = IntSize.Zero,
    var density: Double = 1.0,
) {
    fun assertMatches(buttonHeight: Double, case: String) {
        assertEquals(laidOut.height.toDouble(), minHeight.toDouble(), density, "$case: $this")
        assertEquals(laidOut.height.toDouble(), maxHeight.toDouble(), density, "$case: $this")
        assertEquals(minHeight / density, buttonHeight, 1.0, "$case: $this")
        assertTrue(minHeight / density >= 44.0, "$case: $this")
    }
}

/** Ask for the child's sizes, then lay it out at [widthInPoints]. */
@Composable
internal fun Asking(asked: Asked, widthInPoints: Int, content: @Composable () -> Unit) {
    Layout(content) { measurables, _ ->
        asked.density = density.toDouble()
        val child = measurables.single()
        val width = widthInPoints.dp.roundToPx()
        asked.minHeight = child.minIntrinsicHeight(width)
        asked.maxHeight = child.maxIntrinsicHeight(width)
        asked.maxWidth = child.maxIntrinsicWidth(Constraints.Infinity)
        val placeable = child.measure(Constraints(minWidth = width, maxWidth = width))
        asked.laidOut = IntSize(placeable.width, placeable.height)
        layout(width, placeable.height) { placeable.place(0, 0) }
    }
}

@Composable
private fun TestButton(label: String, modifier: Modifier = Modifier) = NativeButton(label, {}, modifier)
