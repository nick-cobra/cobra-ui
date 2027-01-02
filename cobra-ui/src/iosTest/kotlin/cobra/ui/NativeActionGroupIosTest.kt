package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIView
import platform.UIKit.accessibilityElements
import platform.UIKit.accessibilityLabel
import platform.UIKit.isAccessibilityElement
import platform.darwin.NSObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativeActionGroupIosLayoutTest : NativeActionGroupLayoutTest()

/** The group with the `UIButton`s of [NativeButton], in a window. */
@OptIn(ExperimentalForeignApi::class)
class NativeActionGroupHostTest {
    @Test
    fun aLongerLabelOrLargerTextStacksTheSameButtonsAndTheOppositePutsThemBack() {
        var label by mutableStateOf("Complete job")
        var created = 0
        var width by mutableStateOf(340)
        var fills by mutableStateOf(false)
        val remembered = mutableMapOf<String, Int>()

        @Composable
        fun Action(name: String, label: String, modifier: Modifier = Modifier) {
            remembered[name] = remember { ++created }
            NativeButton(label, {}, modifier)
        }
        buttonWindow({
            NativeActionGroup(Modifier.width(width.dp)) {
                Action("first", "Report")
                Action("second", label, if (fills) Modifier.fillRemainingWidth() else Modifier)
            }
        }) {
            val first = button("Report")
            val second = button("Complete job")
            fun check(stacked: Boolean, case: String) {
                settle()
                assertEquals(listOf(first, second), listOf(button("Report"), button(label)), "$case: another button")
                assertEquals(mapOf("first" to 1, "second" to 2), remembered, case)
                if (stacked) {
                    assertEquals(first.box.bottom + 12, second.box.top, 0.5, case)
                    for (button in buttons) assertEquals(width.toDouble(), button.box.width, 0.5, case)
                } else {
                    assertEquals(first.box.top to first.box.bottom, second.box.top to second.box.bottom, case)
                    if (fills) assertTrue(first.box.width < 120, "$case: ${first.box.width}") else assertEquals(164.0, first.box.width, 0.5, case)
                    assertEquals(340.0 - 12 - first.box.width, second.box.width, 0.5, case)
                    assertEquals(first.box.right + 12, second.box.left, 0.5, case)
                }
                buttons.forEach { it.assertLabelFits(case) }
            }
            for (marked in listOf(false, true, false)) {
                fills = marked
                check(stacked = false, "default, marked: $marked")
                label = "Complete this job before today"
                check(stacked = true, "longer label, marked: $marked")
                label = "Complete job"
                check(stacked = false, "short label again, marked: $marked")
                setTextSize(TestTextSize.Largest)
                check(stacked = true, "larger text, marked: $marked")
                setTextSize(TestTextSize.Default)
                check(stacked = false, "default text again, marked: $marked")
                width = 200
                check(stacked = true, "narrower, marked: $marked")
                width = 340
                check(stacked = false, "default width again, marked: $marked")
            }
        }
    }

    @Test
    fun aParentThatAsksGetsTheSizeTheGroupThenHas() {
        for (textSize in TestTextSize.entries) {
            val sizes = mutableMapOf<String, IntSize>()
            fun Modifier.record(name: String) = onSizeChanged { sizes[name] = it }
            buttonWindow({
                Column {
                    Column(Modifier.width(IntrinsicSize.Max).record("widest")) {
                        NativeActionGroup(Modifier.record("in widest")) {
                            NativeButton("OK", {})
                            NativeButton("Go", {})
                        }
                    }
                    Column(Modifier.width(300.dp).height(IntrinsicSize.Min).record("narrow")) {
                        NativeActionGroup(Modifier.record("in narrow")) {
                            NativeButton("Report", {})
                            NativeButton("Complete this job today", {})
                        }
                    }
                }
            }, textSize) {
                for (parent in listOf("widest", "narrow")) assertEquals(sizes[parent], sizes["in $parent"], "$parent at $textSize")
                val (ok, go) = listOf(button("OK").box, button("Go").box)
                assertEquals(ok.top, go.top, 0.01, "side by side at $textSize")
                assertEquals(ok.width, go.width, 0.01, "side by side at $textSize")
                val (report, complete) = listOf(button("Report").box, button("Complete this job today").box)
                assertEquals(report.bottom + 12, complete.top, 0.5, "stacked at $textSize")
                val scale = sizes.getValue("narrow").width / 300.0
                assertEquals(complete.bottom - report.top, sizes.getValue("narrow").height / scale, 0.5, "stacked at $textSize")
                buttons.forEach { it.assertLabelFits("$textSize") }
            }
        }
    }

    @Test
    fun buttonsAreSideBySideWhenTheWidestHasItsLabelOnOneLineAndStackedOnePixelBelow() {
        val labels = listOf("Report", "OK")
        for (textSize in TestTextSize.entries) {
            // In pixels. Without it, each button is alone.
            var width by mutableStateOf<Int?>(null)
            var fills by mutableStateOf(false)
            val sizes = mutableMapOf<String, IntSize>()
            var space = 0

            @Composable
            fun Action(label: String, modifier: Modifier = Modifier) = NativeButton(label, {}, modifier.onSizeChanged { sizes[label] = it })
            buttonWindow({
                space = with(LocalDensity.current) { 12.dp.roundToPx() }
                when (val set = width) {
                    null -> Column { for (label in labels) Action(label) }
                    else -> NativeActionGroup(Modifier.requiredWidth(with(LocalDensity.current) { set.toDp() })) {
                        Action("Report")
                        Action("OK", if (fills) Modifier.fillRemainingWidth() else Modifier)
                    }
                }
            }, textSize) {
                fun checkLabels(case: String) = buttons.forEach {
                    it.assertLabelFits("$case at $textSize")
                    val label = it.titleLabel!!
                    assertTrue(label.heightInPoints < 1.5 * label.font.lineHeight, "$case at $textSize: more than one line")
                }
                fun check(case: String, expected: List<IntSize>) {
                    settle()
                    assertEquals(expected, labels.map { sizes[it] }, "$case at $textSize")
                    checkLabels(case)
                }
                checkLabels("alone")
                val (report, ok) = labels.map { sizes.getValue(it) }
                val widest = maxOf(report.width, ok.width)
                val shared = IntSize(widest, maxOf(report.height, ok.height))
                val fits = 2 * widest + space
                width = fits
                check("side by side", listOf(shared, shared))
                assertEquals(button("Report").box.top, button("OK").box.top, 0.01, "side by side at $textSize")
                width = fits - 1
                check("stacked", listOf(report, ok).map { IntSize(fits - 1, it.height) })
                assertEquals(button("Report").box.bottom + 12, button("OK").box.top, 0.5, "stacked at $textSize")

                fills = true
                val own = report.width + ok.width + space
                assertTrue(own < fits, "at $textSize")
                for (more in listOf(0, 40)) {
                    width = own + more
                    check("the last fills, $more more", listOf(report.width, ok.width + more).map { IntSize(it, shared.height) })
                }
                width = own - 1
                check("stacked with a mark", listOf(report, ok).map { IntSize(own - 1, it.height) })
            }
        }
    }

    @Test
    fun voiceOverReadsTheActionsInTheDeclaredOrder() {
        val three = listOf("Report", "Assign", "Complete")
        // The second of each pair is the action that is a text.
        val groups = listOf(three to null, listOf("Report", "Complete") to null, three to "Assign")
        // Two actions of which one is marked are side by side in 200 points too.
        for ((labels, text) in groups) for (fills in if (labels == three) listOf(false, true) else listOf(false))
            for (direction in LayoutDirection.entries) for ((width, stacked) in listOf(390 to false, 200 to true)) {
            buttonWindow({
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    NativeActionGroup(Modifier.width(width.dp)) {
                        for (label in labels) {
                            val modifier = if (fills && label == "Complete") Modifier.fillRemainingWidth() else Modifier
                            if (label == text) BasicText(label, modifier) else NativeButton(label, {}, modifier)
                        }
                    }
                }
            }) {
                val case = "$labels, text $text, marked: $fills, $direction, $width wide"
                assertEquals(stacked, button("Report").box.width > 199, case)
                if (text == null) assertPlaces(labels.map { button(it).box }, stacked, width.toDouble(), direction, case, fills)
                assertEquals(labels, button("Report").window!!.accessibleLabels(), case)
            }
        }
    }

    @Test
    fun voiceOverReadsContainersInTheDeclaredOrder() {
        for (direction in LayoutDirection.entries) for ((width, stacked) in listOf(390 to false, 150 to true)) for (parts in 1..2) {
            buttonWindow({
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    NativeActionGroup(Modifier.width(width.dp)) {
                        // Side by side, the button of the first action is below everything in the second.
                        Column(Modifier.semantics { isTraversalGroup = true }) {
                            Spacer(Modifier.height(140.dp))
                            NativeButton("Report", {})
                        }
                        Column(Modifier.semantics { isTraversalGroup = true }) {
                            if (parts == 2) BasicText("Not finished")
                            NativeButton("Complete", {})
                        }
                    }
                }
            }) {
                val case = "$direction, $width wide, $parts in the second"
                assertEquals(stacked, button("Complete").box.top > button("Report").box.bottom, case)
                assertEquals(listOfNotNull("Report", "Not finished".takeIf { parts == 2 }, "Complete"), button("Report").window!!.accessibleLabels(), case)
            }
        }
    }
}

/** Where the buttons of a group are that is [width] points wide. */
private fun assertPlaces(boxes: List<Box>, stacked: Boolean, width: Double, direction: LayoutDirection, case: String, lastFills: Boolean) {
    if (stacked) {
        for (box in boxes) assertEquals(width, box.width, 0.5, case)
        for ((upper, lower) in boxes.zipWithNext()) assertEquals(upper.bottom + 12, lower.top, 0.5, case)
    } else {
        for (box in boxes) {
            if (!lastFills) assertEquals(boxes.first().width, box.width, 0.5, case)
            assertEquals(boxes.first().top to boxes.first().bottom, box.top to box.bottom, case)
        }
        if (lastFills) for (box in boxes.dropLast(1)) assertTrue(box.width < 110, "$case: ${box.width}")
        val fromTheLeft = if (direction == LayoutDirection.Ltr) boxes else boxes.reversed()
        assertEquals(width, fromTheLeft.last().right - fromTheLeft.first().left, 0.5, case)
        for ((left, right) in fromTheLeft.zipWithNext()) assertEquals(left.right + 12, right.left, 0.5, case)
    }
}

private class Box(val left: Double, val top: Double, val width: Double, height: Double) {
    val right = left + width
    val bottom = top + height
}

/** Where the view is in its window. */
@OptIn(ExperimentalForeignApi::class)
private val UIView.box: Box
    get() = convertRect(bounds, toView = null).useContents { Box(origin.x, origin.y, size.width, size.height) }

/** The labels in the order VoiceOver moves through them. */
private fun NSObject.accessibleLabels(): List<String?> = when {
    isAccessibilityElement -> listOf(accessibilityLabel)
    else -> (accessibilityElements ?: (this as? UIView)?.subviews.orEmpty()).flatMap { (it as NSObject).accessibleLabels() }
}
