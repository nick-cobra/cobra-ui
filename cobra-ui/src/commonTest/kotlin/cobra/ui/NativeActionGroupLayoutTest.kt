package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The arrangement on each platform, with actions whose sizes the test chooses. One dp is one pixel. */
@OptIn(ExperimentalTestApi::class)
abstract class NativeActionGroupLayoutTest {
    private val directions = LayoutDirection.entries

    @Test
    fun theGroupIsSideBySideAtExactlyTheWidthThatFitsAndStackedOnePixelBelow() {
        val two = listOf(Label(100), Label(60))
        assertEquals(listOf(IntRect(0, 0, 100, 20), IntRect(112, 0, 212, 20)), layOut(two, 212).actions)
        assertEquals(listOf(IntRect(0, 0, 211, 20), IntRect(0, 32, 211, 52)), layOut(two, 211).actions)
        assertEquals(listOf(IntRect(0, 0, 100, 20), IntRect(105, 0, 205, 20)), layOut(two, 205, spacing = 5.dp).actions)
        assertEquals(listOf(IntRect(0, 0, 204, 20), IntRect(0, 25, 204, 45)), layOut(two, 204, spacing = 5.dp).actions)
        val three = listOf(Label(60), Label(100), Label(30))
        assertEquals(1, layOut(three, 324).actions.distinctBy { it.top }.size)
        assertEquals(3, layOut(three, 323).actions.distinctBy { it.top }.size)
    }

    @Test
    fun sideBySideActionsHaveEqualSizesAndFillTheGroup() {
        val labels = listOf(Label(60, lineHeight = 20), Label(100, lineHeight = 50), Label(30, lineHeight = 30))
        for (count in 2..3) for (direction in directions) for (width in 324..330) {
            val case = "$count actions, $direction, $width wide"
            val group = layOut(labels.take(count), width, direction)
            assertEquals(IntSize(width, 50), group.size, case)
            assertEquals(1, group.actions.distinctBy { it.size }.size, "$case: ${group.actions}")
            assertEquals((width - 12 * (count - 1)) / count, group.actions.first().width, case)
            val fromTheLeft = if (direction == LayoutDirection.Ltr) group.actions else group.actions.reversed()
            assertEquals(0, fromTheLeft.first().left, case)
            assertEquals(width, fromTheLeft.last().right, case)
            for ((left, right) in fromTheLeft.zipWithNext()) assertEquals(true, right.left - left.right in 12..13, "$case: ${group.actions}")
            assertEquals(setOf(0 to 50), group.actions.map { it.top to it.bottom }.toSet(), case)
        }
    }

    @Test
    fun stackedActionsHaveTheFullWidthTheirOwnHeightsAndTheDeclaredOrder() {
        // The second label needs two lines in this width.
        val labels = listOf(Label(60, lineHeight = 20), Label(150, lineHeight = 50), Label(30, lineHeight = 30))
        val expected = listOf(IntRect(0, 0, 100, 20), IntRect(0, 32, 100, 132), IntRect(0, 144, 100, 174))
        for (count in 2..3) for (direction in directions) {
            val group = layOut(labels.take(count), 100, direction)
            assertEquals(expected.take(count), group.actions, "$direction")
            assertEquals(IntSize(100, expected[count - 1].bottom), group.size, "$direction")
        }
    }

    @Test
    fun oneActionFillsTheGroup() {
        for (direction in directions) {
            assertEquals(Group(IntSize(200, 20), listOf(IntRect(0, 0, 200, 20))), layOut(listOf(Label(100)), 200, direction))
            assertEquals(Group(IntSize(60, 40), listOf(IntRect(0, 0, 60, 40))), layOut(listOf(Label(100)), 60, direction))
        }
    }

    @Test
    fun oneActionFillsAGroupWithASetHeight() {
        val failures = mutableListOf<String>()
        for (direction in directions) for (width in listOf(200, 100, 99, 60)) {
            val group = layOut(listOf(Label(100)), width, direction, group = Modifier.height(120.dp))
            if (group != Group(IntSize(width, 120), listOf(IntRect(0, 0, width, 120)))) failures += "$direction $width: $group"
        }
        assertEquals(emptyList(), failures)
    }

    @Test
    fun aSetHeightAppliesToSideBySideActionsAndStackedOnesKeepTheirOwn() {
        val labels = listOf(Label(100), Label(60))
        for (height in listOf(30, 120)) {
            val sideBySide = layOut(labels, 212, group = Modifier.height(height.dp))
            assertEquals(Group(IntSize(212, height), listOf(IntRect(0, 0, 100, height), IntRect(112, 0, 212, height))), sideBySide)
            val stacked = layOut(labels, 100, group = Modifier.height(height.dp))
            assertEquals(Group(IntSize(100, height), listOf(IntRect(0, 0, 100, 20), IntRect(0, 32, 100, 52))), stacked)
        }
    }

    @Test
    fun withoutAWidthLimitAParentThatAsksGetsTheHeightTheGroupThenHas() {
        // As high as it is wide, so its height depends on the width that the group asks with.
        var asked = IntSize.Zero
        val group = layOut(count = 2, width = null, parent = { group -> Column(Modifier.height(IntrinsicSize.Min).onSizeChanged { asked = it }) { group() } }) { _, modifier ->
            Box(modifier.aspectRatio(1f)) { Box(Modifier.size(50.dp, 20.dp)) }
        }
        assertEquals(group.size, asked)
        assertEquals(Group(IntSize(112, 50), listOf(IntRect(0, 0, 50, 50), IntRect(62, 0, 112, 50))), group)
    }

    @Test
    fun actionsThatAskForARangeOfHeightsAreNotCutOffAndKeepTheirOwnHeightWhenStacked() {
        for (own in listOf(60, 40, 20)) {
            fun check(width: Int, parent: Modifier, expected: Group) {
                var asked = IntSize.Zero
                val group = layOut(count = 2, width, parent = { group -> Column(parent.onSizeChanged { asked = it }) { group() } }) { _, modifier ->
                    Layout(modifier = modifier, measurePolicy = Flexible(own))
                }
                assertEquals(expected, group, "$own high, $width wide, $parent")
                assertEquals(group.size, asked, "$own high, $width wide, $parent")
            }
            val stacked = listOf(IntRect(0, 0, 211, own), IntRect(0, own + 12, 211, own + 12 + own))
            for (parent in listOf(Modifier, Modifier.height(IntrinsicSize.Min), Modifier.height(IntrinsicSize.Max))) {
                check(212, parent, Group(IntSize(212, 60), listOf(IntRect(0, 0, 100, 60), IntRect(112, 0, 212, 60))))
                check(211, parent, Group(IntSize(211, 60 + 12 + 60), stacked))
            }
        }
    }

    @Test
    fun anActionOfAColumnKeepsAPartWithAWeight() {
        for (width in listOf(212, 211)) for (parent in listOf(Modifier, Modifier.height(IntrinsicSize.Min), Modifier.height(IntrinsicSize.Max))) {
            val parts = IntArray(2)
            var asked = IntSize.Zero
            val group = layOut(count = 2, width, parent = { group -> Column(parent.onSizeChanged { asked = it }) { group() } }) { index, modifier ->
                Column(modifier) {
                    Box(Modifier.size(100.dp, 20.dp))
                    Box(Modifier.weight(1f).onSizeChanged { parts[index] = it.height }) { Box(Modifier.size(100.dp, 20.dp)) }
                }
            }
            assertEquals(listOf(20, 20), parts.toList(), "$width wide, $parent")
            assertEquals(IntSize(width, if (width == 212) 40 else 40 + 12 + 40), group.size, "$width wide, $parent")
            assertEquals(group.size, asked, "$width wide, $parent")
        }
    }

    @Test
    fun noActionTakesNoSpace() {
        for (width in listOf(200, null)) assertEquals(IntSize.Zero, layOut(emptyList(), width).size)
        for (size in IntrinsicSize.entries) {
            assertEquals(IntSize.Zero, layOut(emptyList(), 200, group = Modifier.width(size).height(size)).size)
        }
    }

    @Test
    fun withoutAWidthLimitTheActionsAreSideBySideEachAsWideAsTheWidest() {
        for (direction in directions) {
            val group = layOut(listOf(Label(60), Label(500), Label(30)), width = null, direction)
            assertEquals(IntSize(1524, 20), group.size)
            val fromTheLeft = listOf(IntRect(0, 0, 500, 20), IntRect(512, 0, 1012, 20), IntRect(1024, 0, 1524, 20))
            assertEquals(if (direction == LayoutDirection.Ltr) fromTheLeft else fromTheLeft.reversed(), group.actions)
        }
    }

    @Test
    fun aParentThatAsksGetsTheSizeTheGroupThenHas() {
        val labels = listOf(Label(100, lineHeight = 20), Label(160, lineHeight = 50))
        fun check(parent: Modifier, width: Int, expected: IntSize, case: String) {
            var asked = IntSize.Zero
            val group = layOut(labels, width) { group -> Column(parent.onSizeChanged { asked = it }) { group() } }
            assertEquals(expected, group.size, case)
            assertEquals(group.size, asked, case)
        }
        check(Modifier.width(IntrinsicSize.Max), 600, IntSize(332, 50), "largest width")
        check(Modifier.width(IntrinsicSize.Min), 600, IntSize(80, 40 + 12 + 100), "smallest width")
        for (size in IntrinsicSize.entries) {
            check(Modifier.height(size), 332, IntSize(332, 50), "$size height, side by side")
            check(Modifier.height(size), 331, IntSize(331, 20 + 12 + 50), "$size height, stacked")
            check(Modifier.height(size), 120, IntSize(120, 20 + 12 + 100), "$size height, stacked with a wrapped label")
            check(Modifier.width(IntrinsicSize.Max).height(size), 600, IntSize(332, 50), "$size height at the largest width")
        }
    }

    @Test
    fun anActionOfARowAndTextWorksInBothArrangements() {
        val labels = listOf("Report", "Complete job")
        val texts = arrayOfNulls<TextLayoutResult>(labels.size)
        for (direction in directions) {
            fun layOut(width: Int?) = layOut(labels.size, width, direction) { index, modifier ->
                Row(modifier) {
                    Box(Modifier.size(16.dp))
                    BasicText(labels[index], onTextLayout = { texts[index] = it })
                }
            }
            fun check(case: String, lines: List<Int>) {
                assertEquals(lines, texts.map { it!!.lineCount }, case)
                for (text in texts) assertFalse(text!!.hasVisualOverflow, case)
            }
            val widest = layOut(width = null).actions.first().width
            assertEquals(16 + texts[1]!!.size.width, widest, "$direction")
            val fits = 2 * widest + 12

            val sideBySide = layOut(fits)
            val height = sideBySide.size.height
            val fromTheLeft = listOf(IntRect(0, 0, widest, height), IntRect(widest + 12, 0, fits, height))
            assertEquals(if (direction == LayoutDirection.Ltr) fromTheLeft else fromTheLeft.reversed(), sideBySide.actions)
            check("$direction, side by side", lines = listOf(1, 1))

            // The second label needs two lines in the smaller width.
            for ((width, lines) in listOf(fits - 1 to 1, widest - 1 to 2)) {
                val case = "$direction, stacked, $width wide"
                val group = layOut(width)
                val (first, second) = texts.map { maxOf(16, it!!.size.height) }
                assertEquals(listOf(IntRect(0, 0, width, first), IntRect(0, first + 12, width, first + 12 + second)), group.actions, case)
                assertEquals(IntSize(width, first + 12 + second), group.size, case)
                check(case, listOf(1, lines))
            }
        }
    }

    @Test
    fun anActionOfBoxWithConstraintsFailsWithComposesErrorAboutIntrinsicMeasurements() {
        for (width in listOf(400, 100)) {
            val error = assertFailsWith<IllegalStateException>("$width wide") {
                layOut(count = 2, width) { _, modifier -> BoxWithConstraints(modifier) { Box(Modifier.size(60.dp, 20.dp)) } }
            }
            val message = error.message.orEmpty()
            assertTrue(message.startsWith("Asking for intrinsic measurements of SubcomposeLayout layouts is not supported"), message)
        }
    }

    private data class Group(val size: IntSize, val actions: List<IntRect>)

    private fun layOut(
        labels: List<Label>,
        width: Int?,
        direction: LayoutDirection = LayoutDirection.Ltr,
        spacing: Dp? = null,
        group: Modifier = Modifier,
        parent: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ): Group = layOut(labels.size, width, direction, spacing, group, parent) { index, modifier ->
        Layout(modifier = modifier, measurePolicy = labels[index])
    }

    private fun layOut(
        count: Int,
        width: Int?,
        direction: LayoutDirection = LayoutDirection.Ltr,
        spacing: Dp? = null,
        group: Modifier = Modifier,
        parent: @Composable (@Composable () -> Unit) -> Unit = { it() },
        action: @Composable (index: Int, modifier: Modifier) -> Unit,
    ): Group {
        var size = IntSize(-1, -1)
        var actions = emptyList<IntRect>()
        runComposeUiTest {
            setContent {
                TestGroup(count, width, direction, spacing, group.onGloballyPositioned { size = it.size }, { actions = it }, parent, action)
            }
            waitForIdle()
        }
        return Group(size, actions)
    }
}

/** A null [width] sets no limit, and a null [spacing] leaves the group its own. */
@Composable
private fun TestGroup(
    count: Int,
    width: Int?,
    direction: LayoutDirection,
    spacing: Dp?,
    modifier: Modifier,
    onActions: (List<IntRect>) -> Unit,
    parent: @Composable (@Composable () -> Unit) -> Unit,
    action: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    val bounds = Array(count) { IntRect.Zero }
    val content: @Composable () -> Unit = {
        repeat(count) { index ->
            action(index, Modifier.onGloballyPositioned {
                bounds[index] = it.boundsInParent().roundToIntRect()
                onActions(bounds.toList())
            })
        }
    }
    CompositionLocalProvider(LocalDensity provides Density(1f), LocalLayoutDirection provides direction) {
        Box(if (width == null) Modifier.wrapContentWidth(unbounded = true) else Modifier.requiredWidth(width.dp)) {
            parent {
                if (spacing == null) NativeActionGroup(modifier, content = content) else NativeActionGroup(modifier, spacing, content)
            }
        }
    }
}

/** Says that it could be 20 to 60 high, and is [own] high when it can choose. */
private data class Flexible(private val own: Int) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints) =
        layout(constraints.constrainWidth(100), constraints.constrainHeight(own)) {}

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = 100
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = 100
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = 20
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = 60
}

/** Like text: [length] pixels on one line, and more lines in less width. Its longest word is half of it. */
private data class Label(val length: Int, val lineHeight: Int = 20) : MeasurePolicy {
    private fun heightAt(width: Int) = (length + width - 1) / width * lineHeight

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints) =
        constraints.constrainWidth(length).let { width ->
            layout(width, constraints.constrainHeight(heightAt(width))) {}
        }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = length / 2
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = length
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = heightAt(width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = heightAt(width)
}
