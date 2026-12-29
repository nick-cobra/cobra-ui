package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSString
import platform.UIKit.NSFontAttributeName
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIControlStateSelected
import platform.UIKit.UIFont
import platform.UIKit.UILabel
import platform.UIKit.UISegmentedControl
import platform.UIKit.sizeWithAttributes
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

private val Bookings = listOf("Upcoming", "Completed")
private val Appearance = listOf("System", "Light", "Dark")

@OptIn(ExperimentalForeignApi::class)
class NativeSegmentedControlMeasuringTest {
    private val UISegmentedControl.uiLabels: List<UILabel> get() = withDescendants().filterIsInstance<UILabel>()

    private val UISegmentedControl.fontSize: Double get() = uiLabels.map { it.font.pointSize }.distinct().single()

    /** As if every label were the selected one, which UIKit draws heavier. The last one is selected here. */
    private fun UISegmentedControl.widestLabel(extraSize: Double = 0.0): Double {
        val selected = uiLabels.single { it.text == titleForSegmentAtIndex(numberOfSegments - 1u) }
        val font = selected.font.fontWithSize(fontSize + extraSize)
        return uiLabels.maxOf {
            (it.text as NSString).sizeWithAttributes(mapOf<Any?, Any?>(NSFontAttributeName to font)).useContents { width }
        }
    }

    /** UIKit gives a label a frame it does not fit when it has to cut the label off. */
    private fun UISegmentedControl.assertLabelsFit(labels: List<String>, case: String) {
        layoutIfNeeded()
        assertEquals(labels.toSet(), uiLabels.map { it.text }.toSet(), case)
        for (label in uiLabels) {
            val needed = label.sizeThatFits(CGSizeMake(Double.MAX_VALUE, Double.MAX_VALUE)).useContents { width to height }
            assertTrue(label.widthInPoints >= needed.first - 0.5, "$case: ${label.text} needs $needed, has ${label.widthInPoints}")
            assertTrue(heightInPoints >= needed.second, "$case: ${label.text} needs $needed, control has $heightInPoints")
        }
    }

    private fun UISegmentedControl.assertLargestLabelsThatFit(labels: List<String>, width: Int) {
        val case = "$labels in $width"
        assertEquals(width.toDouble(), widthInPoints, 0.01, case)
        assertLabelsFit(labels, case)
        val room = floor(width.toDouble() / labels.size) - 12
        assertTrue(widestLabel() <= room, case)
        assertTrue(widestLabel(extraSize = 0.5) > room, "$case: a larger size than $fontSize fits")
        assertTrue(uikitCutsOffLabels(fontSize + 2), "$case: UIKit shows labels 2 points larger than $fontSize in full")
    }

    /**
     * Whether UIKit itself has too little room for a label at [size], if that label is the selected one. The control
     * has its own fonts again afterwards.
     */
    private fun UISegmentedControl.uikitCutsOffLabels(size: Double): Boolean {
        val states = listOf(UIControlStateNormal, UIControlStateSelected)
        val own = states.map { titleTextAttributesForState(it) }
        val font = (own.last()!![NSFontAttributeName] as UIFont).fontWithSize(size)
        for (state in states) setTitleTextAttributes(mapOf<Any?, Any?>(NSFontAttributeName to font), forState = state)
        layoutIfNeeded()
        assertEquals(size, fontSize)
        val cutOff = uiLabels.any { label ->
            label.widthInPoints < label.sizeThatFits(CGSizeMake(Double.MAX_VALUE, Double.MAX_VALUE)).useContents { width } - 0.5
        }
        for ((state, attributes) in states.zip(own)) setTitleTextAttributes(attributes, forState = state)
        layoutIfNeeded()
        return cutOff
    }

    @Test
    fun atTheDefaultTextSizeTheControlHasUIKitsLabelsAndIsAtLeast44PointsHigh() {
        buttonWindow({ TestControl(Appearance) }) {
            val control = segmentedControls.single()
            assertEquals(13.0, control.fontSize)
            assertEquals(44.0, control.heightInPoints, 0.01)
            control.assertLabelsFit(Appearance, "default")
            val widths = List(3) { control.uiLabels.map { label -> label.superview!!.widthInPoints } }.flatten()
            assertTrue(widths.max() - widths.min() <= 1.0, "every segment has the same width: $widths")
        }
    }

    @Test
    fun theControlIsAsWideAsItsLabelsNeedAndFollowsTheTextSize() {
        for (labels in listOf(Appearance, listOf("Day", "Week"))) buttonWindow({ TestControl(labels) }) {
            val control = segmentedControls.single()
            val (width, height) = control.widthInPoints to control.heightInPoints
            assertTrue(width < 250, "$width")
            setTextSize(TestTextSize.Largest)
            assertTrue(control.fontSize > 30, "${control.fontSize}")
            assertTrue(control.widthInPoints > width, "$labels: $width then ${control.widthInPoints}")
            assertTrue(control.heightInPoints > height, "$labels: $height then ${control.heightInPoints}")
            control.assertLabelsFit(labels, "larger")
            setTextSize(TestTextSize.Default)
            assertEquals(13.0, control.fontSize)
            assertEquals(width to height, control.widthInPoints to control.heightInPoints)
        }
    }

    /** With a density of its own, Compose does not measure the control again for a new text size. */
    @Test
    fun theControlFollowsTheTextSizeWhateverTheAppsDensity() {
        val density = Density(3f, fontScale = 1f)
        buttonWindow({ CompositionLocalProvider(LocalDensity provides density) { TestControl(Appearance) } }) {
            val control = segmentedControls.single()
            val width = control.widthInPoints
            setTextSize(TestTextSize.Largest)
            assertTrue(control.fontSize > 30, "${control.fontSize}")
            assertTrue(control.widthInPoints > width, "$width then ${control.widthInPoints}")
            control.assertLabelsFit(Appearance, "larger")
        }
    }

    /** 272 points is the width between the margins of the sample's Gallery in a window 320 points wide. */
    @Test
    fun aNarrowControlHasTheLargestLabelsThatFitOnOneLine() {
        for (labels in listOf(Bookings, Appearance)) for (width in listOf(200, 272)) {
            buttonWindow({ TestControl(labels, Modifier.width(width.dp)) }, TestTextSize.Largest) {
                val control = segmentedControls.single()
                assertTrue(control.fontSize > 15, "$labels in $width: ${control.fontSize}")
                control.assertLargestLabelsThatFit(labels, width)
            }
        }
    }

    /** Such as after a rotation, or in a window that the person resizes. */
    @Test
    fun aMountedControlChoosesItsFontAgainForANewWidthAndForANewTextSize() {
        for (labels in listOf(Bookings, Appearance)) {
            var width by mutableStateOf(200)
            buttonWindow({ TestControl(labels, Modifier.width(width.dp)) }, TestTextSize.Largest) {
                val control = segmentedControls.single()
                control.assertLargestLabelsThatFit(labels, 200)
                val narrow = control.fontSize
                width = 272
                settle()
                assertSame(control, segmentedControls.single())
                assertTrue(control.fontSize > narrow + 1, "$labels: $narrow in 200, then ${control.fontSize} in 272")
                control.assertLargestLabelsThatFit(labels, 272)
                val wide = control.fontSize
                setTextSize(TestTextSize.Default)
                assertEquals(13.0, control.fontSize, "$labels at the default text size")
                setTextSize(TestTextSize.Largest)
                assertEquals(wide, control.fontSize, "$labels at the largest text size again")
                width = 200
                settle()
                assertSame(control, segmentedControls.single())
                assertEquals(narrow, control.fontSize, "$labels in 200 again")
                control.assertLargestLabelsThatFit(labels, 200)
            }
        }
    }

    @Test
    fun labelsThatNeverFitKeepTheStandardSize() {
        for (textSize in TestTextSize.entries) {
            val labels = listOf("Training sessions", "Weekend matches")
            buttonWindow({ TestControl(labels, Modifier.width(160.dp)) }, textSize) {
                val control = segmentedControls.single()
                assertEquals(13.0, control.fontSize, "$textSize")
                // UIKit makes the accessibility elements of the segments only in an app that a screen reader or a UI test
                // reads. PackagingSegmentedControlTests checks their labels there.
                assertEquals(labels, List(2) { control.titleForSegmentAtIndex(it.toULong()) }, "$textSize")
                assertEquals(160.0, control.widthInPoints, 0.01, "$textSize")
            }
        }
    }

    @Test
    fun aRowOfMinimumHeightGivesTheButtonTheHeightOfTheControl() {
        for (textSize in TestTextSize.entries) buttonWindow({
            Row(Modifier.width(360.dp).height(IntrinsicSize.Min)) {
                TestControl(Bookings, Modifier.width(280.dp).fillMaxHeight())
                NativeButton("OK", {}, Modifier.width(80.dp).fillMaxHeight())
            }
        }, textSize) {
            val control = segmentedControls.single()
            assertEquals(buttons.single().heightInPoints, control.heightInPoints, 0.01, "$textSize")
            control.assertLabelsFit(Bookings, "$textSize")
        }
    }

    @Test
    fun aColumnOfMaximumWidthIsAsWideAsTheControl() {
        for (textSize in TestTextSize.entries) buttonWindow({
            Column {
                TestControl(listOf("Day", "Week"))
                Column(Modifier.width(IntrinsicSize.Max)) {
                    TestControl(listOf("Day", "Week"), Modifier.fillMaxWidth())
                    TestControl(listOf("A", "B"), Modifier.fillMaxWidth())
                }
            }
        }, textSize) {
            val widths = segmentedControls.map { it.widthInPoints }
            assertEquals(3, widths.size)
            assertEquals(1, widths.distinct().size, "$textSize: $widths")
            segmentedControls.first().assertLabelsFit(listOf("Day", "Week"), "$textSize")
        }
    }

    @Test
    fun theReportedSizeIsTheSizeTheControlThenHas() {
        for (textSize in TestTextSize.entries) for (labels in listOf(Bookings, Appearance)) for (width in listOf(200, 272, 340)) {
            var shown by mutableStateOf(listOf("A", "B"))
            val asked = Asked()
            buttonWindow({ Asking(asked, width) { TestControl(shown) } }, textSize) {
                val before = asked.maxWidth
                shown = labels
                settle()
                val control = segmentedControls.single()
                val case = "$labels at $textSize, $width wide"
                asked.assertMatches(control.heightInPoints, case)
                assertTrue(asked.maxWidth > before, case)
                control.assertLabelsFit(labels, case)
                val other = TestTextSize.entries.single { it != textSize }
                setTextSize(other)
                asked.assertMatches(control.heightInPoints, "$case, then $other")
            }
        }
    }
}

@Composable
private fun TestControl(labels: List<String>, modifier: Modifier = Modifier) =
    NativeSegmentedControl(labels.map { NativeSegment(it, it) }, labels.last(), {}, modifier)
