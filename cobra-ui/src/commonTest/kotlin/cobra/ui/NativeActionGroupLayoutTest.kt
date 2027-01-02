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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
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
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The arrangement on each platform, with actions whose sizes the test chooses. One dp is one pixel. */
@OptIn(ExperimentalTestApi::class)
abstract class NativeActionGroupLayoutTest {
    private val directions = LayoutDirection.entries

    /** One that takes the group as it is, and two that ask for its height first. */
    private val parents = listOf(Modifier, Modifier.height(IntrinsicSize.Min), Modifier.height(IntrinsicSize.Max))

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
        // They overlap, and one pixel is left over for the spaces.
        val overlapping = layOut(List(3) { Label(75) }, 202, spacing = (-12).dp).actions
        assertEquals(listOf(IntRect(0, 0, 75, 20), IntRect(63, 0, 138, 20), IntRect(127, 0, 202, 20)), overlapping)
    }

    @Test
    fun theMarkedActionFillsWhatTheOthersLeaveAndStackedItHasThePlaceOfAnyOther() {
        val labels = listOf(Label(60, lineHeight = 20), Label(100, lineHeight = 50), Label(30, lineHeight = 30))
        // The labels and two spaces. With equal shares they need 324.
        val fits = 60 + 100 + 30 + 2 * 12
        for (filling in labels.indices) for (direction in directions) for (parent in parents) {
            fun layOut(width: Int, vararg filling: Int) = layOutIn(parent, labels.size, width, direction, filling.toSet()) { index, modifier ->
                Layout(modifier = modifier, measurePolicy = labels[index])
            }
            for (width in listOf(fits, fits + 1, 400)) {
                val widths = labels.mapIndexed { index, label -> if (index == filling) label.length + width - fits else label.length }
                val expected = widths.indices.map { index ->
                    val start = widths.take(index).sum() + 12 * index
                    val left = if (direction == LayoutDirection.Ltr) start else width - start - widths[index]
                    IntRect(left, 0, left + widths[index], 50)
                }
                assertEquals(Group(IntSize(width, 50), expected), layOut(width, filling), "$filling fills, $direction, $width wide, $parent")
            }
            for (width in listOf(fits - 1, 80)) {
                assertEquals(layOut(width), layOut(width, filling), "$filling is marked, $direction, $width wide, $parent")
                assertEquals(3, layOut(width, filling).actions.distinctBy { it.top }.size, "$filling is marked, $direction, $width wide, $parent")
            }
        }
    }

    @Test
    fun aSecondMarkedActionIsRefusedInBothArrangements() {
        for (width in listOf(400, 100, null)) assertFailsWith<IllegalArgumentException>("$width wide") {
            layOut(listOf(Label(60), Label(100), Label(30)), width, filling = setOf(0, 2))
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
        for (direction in directions) for (filling in listOf(emptySet(), setOf(0))) {
            assertEquals(Group(IntSize(200, 20), listOf(IntRect(0, 0, 200, 20))), layOut(listOf(Label(100)), 200, direction, filling = filling))
            assertEquals(Group(IntSize(60, 40), listOf(IntRect(0, 0, 60, 40))), layOut(listOf(Label(100)), 60, direction, filling = filling))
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
        val equal = listOf(60, 40, 20).map { own -> List(3) { own } }
        for (heights in equal + listOf(listOf(60, 40, 20), listOf(20, 40, 60))) for (count in 2..3) for (direction in directions) for (parent in parents) {
            val own = heights.take(count)
            val case = "$own high, $direction, $parent"
            fun layOut(width: Int) = layOutIn(parent, count, width, direction) { index, modifier ->
                Layout(modifier = modifier, measurePolicy = Flexible(own[index]))
            }
            val fits = 100 * count + 12 * (count - 1)
            assertEquals(sideBySide(count, 100, 60, direction), layOut(fits), case)

            val group = layOut(fits - 1)
            assertEquals(stacked(fits - 1, own).actions, group.actions, case)
            assertEquals(IntSize(fits - 1, 60 * count + 12 * (count - 1)), group.size, case)
            assertEquals(60 * count - own.sum(), group.size.height - group.actions.last().bottom, "$case: the rest is after the last action")
        }
    }

    @Test
    fun anActionOfAColumnKeepsAPartWithAWeight() {
        // Each can grow, and only up to what it asks for itself.
        for (asks in listOf(listOf(20, 20), listOf(20, 50), listOf(50, 20))) for (direction in directions) for (parent in parents) {
            val parts = IntArray(2)
            fun layOut(width: Int) = layOutIn(parent, count = 2, width, direction) { index, modifier ->
                Column(modifier) {
                    Box(Modifier.size(100.dp, 20.dp))
                    Box(Modifier.weight(1f).onSizeChanged { parts[index] = it.height }) { Box(Modifier.size(100.dp, asks[index].dp)) }
                }
            }
            val case = "$asks, $direction, $parent"
            assertEquals(sideBySide(2, 100, 20 + asks.max(), direction), layOut(212), case)
            assertEquals(List(2) { asks.max() }, parts.toList(), "$case, side by side")
            assertEquals(stacked(211, asks.map { 20 + it }), layOut(211), case)
            assertEquals(asks, parts.toList(), "$case, stacked")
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
    fun withoutAWidthLimitAGroupWithAMarkedActionGivesEachTheWidthItAsksFor() {
        val labels = listOf(Label(60), Label(500), Label(30))
        val expected = listOf(IntRect(0, 0, 60, 20), IntRect(72, 0, 572, 20), IntRect(584, 0, 614, 20))
        assertEquals(Group(IntSize(614, 20), expected), layOut(labels, width = null, filling = setOf(1)))
        // A smallest width leaves more, and the marked action fills that too.
        val wider = listOf(IntRect(0, 0, 60, 20), IntRect(72, 0, 658, 20), IntRect(670, 0, 700, 20))
        assertEquals(Group(IntSize(700, 20), wider), layOut(labels, width = null, group = Modifier.widthIn(min = 700.dp), filling = setOf(1)))
    }

    @Test
    fun aParentThatAsksGetsTheSizeTheGroupThenHas() {
        val labels = listOf(Label(100, lineHeight = 20), Label(160, lineHeight = 50))
        fun check(parent: Modifier, width: Int, expected: IntSize, case: String, filling: Set<Int> = emptySet()) {
            var asked = IntSize.Zero
            val group = layOut(labels, width, filling = filling) { group -> Column(parent.onSizeChanged { asked = it }) { group() } }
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
            check(Modifier.width(IntrinsicSize.Max).height(size), 600, IntSize(272, 50), "$size height at the largest width, one fills", setOf(1))
            check(Modifier.width(IntrinsicSize.Min).height(size), 600, IntSize(80, 40 + 12 + 100), "$size height at the smallest width, one is marked", setOf(1))
        }
    }

    @Test
    fun aTextIsAnActionItself() {
        val labels = listOf("Report", "Complete\nthis job today")
        val texts = arrayOfNulls<TextLayoutResult>(labels.size)
        for (direction in directions) for (parent in parents) {
            fun layOut(width: Int?) = layOutIn(parent, labels.size, width, direction) { index, modifier ->
                BasicText(labels[index], modifier, onTextLayout = { texts[index] = it })
            }
            // The height of the lines, whatever height the group gives the text.
            fun heights() = texts.map { ceil(it!!.multiParagraph.height).toInt() }
            val case = "$direction, $parent"
            val widest = layOut(width = null).actions.first().width
            assertEquals(texts.maxOf { ceil(it!!.multiParagraph.maxIntrinsicWidth).toInt() }, widest, case)
            val fits = 2 * widest + 12

            val group = layOut(fits)
            assertEquals(listOf(1, 2), texts.map { it!!.lineCount }, case)
            assertEquals(sideBySide(2, widest, heights().max(), direction), group, case)

            // The second label needs one more line in the smaller width.
            for ((width, lines) in listOf(fits - 1 to 2, widest - 1 to 3)) {
                val stacked = layOut(width)
                assertEquals(listOf(1, lines), texts.map { it!!.lineCount }, "$case, $width wide")
                assertEquals(stacked(width, heights()), stacked, "$case, $width wide")
            }
        }
    }

    @Test
    fun aBoxIsAnActionItself() {
        for (direction in directions) for (parent in parents) {
            fun layOut(width: Int) = layOutIn(parent, count = 2, width, direction) { index, modifier ->
                Box(modifier) { Box(Modifier.size(100.dp, listOf(20, 50)[index].dp)) }
            }
            assertEquals(sideBySide(2, 100, 50, direction), layOut(212), "$direction, $parent")
            assertEquals(stacked(211, listOf(20, 50)), layOut(211), "$direction, $parent")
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
            val tallest = texts.maxOf { maxOf(16, it!!.size.height) }
            assertEquals(sideBySide(2, widest, tallest, direction), sideBySide, "$direction")
            check("$direction, side by side", lines = listOf(1, 1))

            // The second label needs two lines in the smaller width.
            for ((width, lines) in listOf(fits - 1 to 1, widest - 1 to 2)) {
                val case = "$direction, stacked, $width wide"
                val group = layOut(width)
                assertEquals(stacked(width, texts.map { maxOf(16, it!!.size.height) }), group, case)
                check(case, listOf(1, lines))
            }
        }
    }

    @Test
    fun anActionOfBoxWithConstraintsOrALazyListFailsWithComposesErrorAboutIntrinsicMeasurements() {
        val actions = mapOf<String, @Composable (Modifier) -> Unit>(
            "BoxWithConstraints" to { BoxWithConstraints(it) { Box(Modifier.size(60.dp, 20.dp)) } },
            "LazyColumn" to { LazyColumn(it) { item { Box(Modifier.size(60.dp, 20.dp)) } } },
        )
        for ((name, action) in actions) for (width in listOf(400, 100)) {
            val error = assertFailsWith<IllegalStateException>("$name, $width wide") {
                layOut(count = 2, width) { _, modifier -> action(modifier) }
            }
            val message = error.message.orEmpty()
            assertTrue(message.startsWith("Asking for intrinsic measurements of SubcomposeLayout layouts is not supported"), "$name: $message")
        }
    }

    private data class Group(val size: IntSize, val actions: List<IntRect>)

    /** What is expected of [count] actions with the usual space between them. */
    private fun sideBySide(count: Int, share: Int, height: Int, direction: LayoutDirection): Group {
        val fromTheLeft = List(count) { IntRect(it * (share + 12), 0, it * (share + 12) + share, height) }
        return Group(IntSize(fromTheLeft.last().right, height), if (direction == LayoutDirection.Ltr) fromTheLeft else fromTheLeft.reversed())
    }

    /** What is expected of actions with these [heights], the usual space between them and nothing after the last. */
    private fun stacked(width: Int, heights: List<Int>): Group {
        val actions = heights.mapIndexed { index, height -> (heights.take(index).sum() + 12 * index).let { IntRect(0, it, width, it + height) } }
        return Group(IntSize(width, actions.last().bottom), actions)
    }

    /** The group in a [parent], which must get the size that the group has. */
    private fun layOutIn(
        parent: Modifier,
        count: Int,
        width: Int?,
        direction: LayoutDirection,
        filling: Set<Int> = emptySet(),
        action: @Composable (index: Int, modifier: Modifier) -> Unit,
    ): Group {
        var asked = IntSize.Zero
        val group = layOut(count, width, direction, filling = filling, parent = { group -> Column(parent.onSizeChanged { asked = it }) { group() } }, action = action)
        assertEquals(group.size, asked, "$width wide, $direction, $parent")
        return group
    }

    private fun layOut(
        labels: List<Label>,
        width: Int?,
        direction: LayoutDirection = LayoutDirection.Ltr,
        spacing: Dp? = null,
        group: Modifier = Modifier,
        filling: Set<Int> = emptySet(),
        parent: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ): Group = layOut(labels.size, width, direction, spacing, group, filling, parent) { index, modifier ->
        Layout(modifier = modifier, measurePolicy = labels[index])
    }

    private fun layOut(
        count: Int,
        width: Int?,
        direction: LayoutDirection = LayoutDirection.Ltr,
        spacing: Dp? = null,
        group: Modifier = Modifier,
        filling: Set<Int> = emptySet(),
        parent: @Composable (@Composable () -> Unit) -> Unit = { it() },
        action: @Composable (index: Int, modifier: Modifier) -> Unit,
    ): Group {
        var size = IntSize(-1, -1)
        var actions = emptyList<IntRect>()
        runComposeUiTest {
            setContent {
                TestGroup(count, width, direction, spacing, filling, group.onGloballyPositioned { size = it.size }, { actions = it }, parent, action)
            }
            waitForIdle()
        }
        return Group(size, actions)
    }
}

/** A null [width] sets no limit, and a null [spacing] leaves the group its own. The actions in [filling] are marked. */
@Composable
private fun TestGroup(
    count: Int,
    width: Int?,
    direction: LayoutDirection,
    spacing: Dp?,
    filling: Set<Int>,
    modifier: Modifier,
    onActions: (List<IntRect>) -> Unit,
    parent: @Composable (@Composable () -> Unit) -> Unit,
    action: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    val bounds = Array(count) { IntRect.Zero }
    val content: @Composable NativeActionGroupScope.() -> Unit = {
        repeat(count) { index ->
            action(index, (if (index in filling) Modifier.fillRemainingWidth() else Modifier).onGloballyPositioned {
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
