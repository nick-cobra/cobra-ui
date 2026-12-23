package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
        val remembered = mutableMapOf<String, Int>()

        @Composable
        fun Action(name: String, label: String) {
            remembered[name] = remember { ++created }
            NativeButton(label, {})
        }
        buttonWindow({
            NativeActionGroup(Modifier.width(width.dp)) {
                Action("first", "Report")
                Action("second", label)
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
                    for (button in buttons) assertEquals(164.0, button.box.width, 0.5, case)
                    assertEquals(first.box.right + 12, second.box.left, 0.5, case)
                }
                buttons.forEach { it.assertLabelFits(case) }
            }
            check(stacked = false, "default")
            label = "Complete this job today"
            check(stacked = true, "longer label")
            label = "Complete job"
            check(stacked = false, "short label again")
            setTextSize(TestTextSize.Largest)
            check(stacked = true, "larger text")
            setTextSize(TestTextSize.Default)
            check(stacked = false, "default text again")
            width = 200
            check(stacked = true, "narrower")
            width = 340
            check(stacked = false, "default width again")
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
    fun voiceOverReadsTheButtonsInTheDeclaredOrder() {
        val labels = listOf("Report", "Assign", "Complete")
        for (direction in LayoutDirection.entries) for ((width, stacked) in listOf(390 to false, 200 to true)) {
            buttonWindow({
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    NativeActionGroup(Modifier.width(width.dp)) { for (label in labels) NativeButton(label, {}) }
                }
            }) {
                val case = "$direction, $width wide"
                assertEquals(stacked, button("Report").box.width > 199, case)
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
