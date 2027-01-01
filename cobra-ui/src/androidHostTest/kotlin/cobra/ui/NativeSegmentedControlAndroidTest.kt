package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val Appearance = listOf(NativeSegment("system", "System"), NativeSegment("light", "Light"), NativeSegment("dark", "Dark"))
private val Bookings = listOf(NativeSegment("upcoming", "Upcoming"), NativeSegment("completed", "Completed"))
private val SelectedFill = Color(0xFF203040)
private val Tagged = Appearance.map { it.copy(testTag = "appearance-${it.id}") }

/** A new label, order, number and tag, each after the one before. */
private val TaggedChanges = listOf(
    Tagged,
    Tagged.map { it.copy(label = "${it.label} look") },
    Tagged.reversed(),
    listOf(NativeSegment("auto", "Automatic", testTag = "appearance-auto")) + Tagged,
    Tagged.drop(1),
    Tagged.map { it.copy(testTag = "look-${it.id}") },
)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeSegmentedControlAndroidTest {
    private fun ComposeUiTest.selectedLabels(): List<String> {
        waitForIdle()
        return onAllNodes(isSelectable()).fetchSemanticsNodes().filter { it.config[SemanticsProperties.Selected] }
            .map { it.config[SemanticsProperties.Text].single().text }
    }

    @Test
    fun aTapReportsAnotherSegmentOnceAndTheSelectedOneNever() = runComposeUiTest {
        var selected by mutableStateOf("system")
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, selected, { calls += it; selected = it }) } }
        onNodeWithText("System").performClick()
        waitForIdle()
        assertEquals(emptyList(), calls)
        onNodeWithText("Dark").performClick()
        assertEquals(listOf("Dark"), selectedLabels())
        onNodeWithText("Dark").performClick()
        waitForIdle()
        assertEquals(listOf("dark"), calls)
    }

    @Test
    fun theSelectionStaysUnlessTheAppTakesTheNewOne() = runComposeUiTest {
        var selected by mutableStateOf("light")
        var takes = false
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, selected, { calls += it; if (takes) selected = it }) } }
        onNodeWithText("Dark").performClick()
        assertEquals(listOf("Light"), selectedLabels())
        assertEquals(listOf("dark"), calls)
        takes = true
        onNodeWithText("Dark").performClick()
        assertEquals(listOf("Dark"), selectedLabels())
        selected = "system"
        assertEquals(listOf("System"), selectedLabels())
        assertEquals(2, calls.size, "only a tap is reported")
    }

    @Test
    fun withoutASelectionNoSegmentIsSelectedOrFilled() {
        // The selected segment shows that the test finds a fill.
        for ((selected, enabled) in listOf("light" to true, null to true, null to false)) runComposeUiTest {
            setContent {
                MaterialTheme(lightColorScheme(secondaryContainer = SelectedFill)) {
                    NativeSegmentedControl(Appearance, selected, {}, Modifier.padding(top = 200.dp).testTag("control"), enabled)
                }
            }
            val case = "$selected, enabled: $enabled"
            assertEquals(Appearance.filter { it.id == selected }.map { it.label }, selectedLabels(), case)
            val pixels = onNodeWithTag("control").captureToImage().toPixelMap()
            assertEquals(selected != null, (0 until pixels.width).any { pixels[it, pixels.height * 3 / 4] == SelectedFill }, case)
            onAllNodes(isSelectable()).assertCountEquals(3)
            for (segment in Appearance) {
                val config = onNodeWithText(segment.label).fetchSemanticsNode().config
                assertEquals(Role.RadioButton, config[SemanticsProperties.Role], "$case: ${segment.label}")
                assertEquals(!enabled, SemanticsProperties.Disabled in config, "$case: ${segment.label}")
            }
        }
    }

    @Test
    fun theFirstTapIsReportedOnceAndNothingStaysSelectedUnlessTheAppTakesIt() = runComposeUiTest {
        var selected by mutableStateOf<String?>(null)
        var takes = false
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, selected, { calls += it; if (takes) selected = it }) } }
        for (count in 1..2) {
            onNodeWithText("Dark").performClick()
            assertEquals(emptyList(), selectedLabels(), "the app kept no selection")
            assertEquals(List(count) { "dark" }, calls)
        }
        takes = true
        repeat(2) {
            onNodeWithText("Dark").performClick()
            assertEquals(listOf("Dark"), selectedLabels())
            assertEquals(List(3) { "dark" }, calls, "a tap on the selected segment is not reported")
        }
    }

    @Test
    fun aChangeToNoSelectionAndBackIsShownAndNotReported() = runComposeUiTest {
        var selected by mutableStateOf<String?>("light")
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, selected, { calls += it }) } }
        for (next in listOf("light", null, "light", null, "dark")) {
            selected = next
            assertEquals(Appearance.filter { it.id == next }.map { it.label }, selectedLabels(), "$next")
        }
        assertEquals(emptyList(), calls)
    }

    @Test
    fun aTapOnEachSegmentFoundByItsTagSelectsIt() = runComposeUiTest {
        var segments by mutableStateOf(Tagged)
        var selected by mutableStateOf<String?>(null)
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { NativeSegmentedControl(segments, selected, { calls += it; selected = it }) } }
        for (change in TaggedChanges) {
            selected = null
            segments = change
            calls.clear()
            for (segment in change) {
                onNodeWithTag(segment.testTag!!).assertTextEquals(segment.label).performClick()
                assertEquals(listOf(segment.label), selectedLabels(), "$segment")
            }
            assertEquals(change.map { it.id }, calls)
        }
    }

    @Test
    fun aTagChangesNothingForAScreenReader() {
        for (enabled in listOf(true, false)) {
            val (untagged, tagged) = listOf(Appearance, Tagged).map { segments ->
                lateinit var spoken: List<Map<SemanticsPropertyKey<*>, Any?>>
                val calls = mutableListOf<String>()
                runComposeUiTest {
                    setContent { MaterialTheme { NativeSegmentedControl(segments, "light", { calls += it }, enabled = enabled) } }
                    val nodes = onAllNodes(isSelectable())
                    spoken = nodes.fetchSemanticsNodes().map { node ->
                        node.config.filter { (key, _) -> key != SemanticsProperties.TestTag }.associate { (key, value) ->
                            // Each composition has its own functions and its own object for the background.
                            key to when {
                                value is AccessibilityAction<*> -> value.label to (value.action != null)
                                key.name == "BackgroundColor" -> value?.let { it::class }
                                else -> value
                            }
                        }
                    }
                    for (index in segments.indices) nodes[index].performSemanticsAction(SemanticsActions.OnClick)
                }
                spoken to calls
            }
            assertEquals(3, tagged.first.size)
            assertEquals(untagged, tagged, "enabled: $enabled")
        }
    }

    @Test
    fun aSegmentWithoutATagHasNone() = runComposeUiTest {
        var segments by mutableStateOf(Appearance)
        setContent { MaterialTheme { NativeSegmentedControl(segments, "light", {}) } }
        for (change in listOf(Appearance, Tagged, Appearance, Tagged.take(1) + Appearance.drop(1))) {
            segments = change
            waitForIdle()
            val tags = onAllNodes(isSelectable()).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.TestTag) }
            assertEquals(change.map { it.testTag }, tags)
            for (tag in Tagged.map { it.testTag!! }) onAllNodesWithTag(tag).assertCountEquals(if (tag in tags) 1 else 0)
        }
    }

    @Test
    fun everyChangeIsShownAndTheSelectionStaysOnItsId() = runComposeUiTest {
        var segments by mutableStateOf(Appearance)
        var selected by mutableStateOf("light")
        var enabled by mutableStateOf(true)
        val calls = mutableListOf<String>()
        var callback by mutableStateOf<(String) -> Unit>({ calls += "first $it" })
        setContent { MaterialTheme { NativeSegmentedControl(segments, selected, callback, enabled = enabled) } }
        fun check(step: String) {
            assertEquals(listOf(segments.single { it.id == selected }.label), selectedLabels(), step)
            val nodes = onAllNodes(isSelectable()).fetchSemanticsNodes().sortedBy { it.boundsInRoot.left }
            assertEquals(segments.map { it.label }, nodes.map { it.config[SemanticsProperties.Text].single().text }, step)
            assertTrue(nodes.all { (SemanticsProperties.Disabled in it.config) != enabled }, step)
        }
        check("mount")
        segments = Appearance.map { it.copy(label = "${it.label} look") }
        check("labels")
        selected = "dark"
        check("selection")
        segments = segments.reversed()
        check("reorder")
        segments = listOf(NativeSegment("auto", "Automatic")) + segments + NativeSegment("dim", "Dim")
        check("add before and after")
        segments = segments.filter { it.id == "light" || it.id == "dark" }
        check("remove others")
        enabled = false
        check("disabled")
        enabled = true
        check("enabled")
        onNodeWithText("Light look").performClick()
        waitForIdle()
        callback = { calls += "second $it" }
        waitForIdle()
        onNodeWithText("Light look").performClick()
        waitForIdle()
        assertEquals(listOf("first light", "second light"), calls)
    }

    @Test
    fun aDisabledControlCallsNothing() = runComposeUiTest {
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, "light", { calls += it }, enabled = false) } }
        for (segment in Appearance) {
            onNodeWithText(segment.label).performClick()
            onNodeWithText(segment.label).fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        }
        assertEquals(listOf("Light"), selectedLabels())
        assertEquals(emptyList(), calls)
    }

    @Test
    fun anActionKeptFromAMountedControlCallsNothingAfterItsRemoval() = runComposeUiTest {
        var shown by mutableStateOf(true)
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { if (shown) NativeSegmentedControl(Appearance, "light", { calls += it }) } }
        val kept = onNodeWithText("Dark").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        runOnIdle { kept() }
        assertEquals(listOf("dark"), calls, "the kept action is the one a tap runs")
        shown = false
        waitForIdle()
        onNodeWithText("Dark").assertDoesNotExist()
        runOnIdle { kept() }
        assertEquals(listOf("dark"), calls)
    }

    @Test
    fun anActionKeptFromADisabledControlCallsNothingAfterItsRemoval() = runComposeUiTest {
        var shown by mutableStateOf(true)
        val calls = mutableListOf<String>()
        setContent { MaterialTheme { if (shown) NativeSegmentedControl(Appearance, "light", { calls += it }, enabled = false) } }
        val kept = onNodeWithText("Dark").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        shown = false
        waitForIdle()
        runOnIdle { kept() }
        assertEquals(emptyList(), calls)
    }

    @Test
    fun segmentsThatCannotBeShownAreRefused() {
        val refused = listOf(
            Appearance.take(1) to "system",
            List(6) { NativeSegment("id$it", "Day $it") } to "id0",
            Appearance + Appearance.first() to "system",
            Appearance to "unknown",
            Appearance.take(1) to null,
            List(6) { NativeSegment("id$it", "Day $it") } to null,
            Appearance + Appearance.first() to null,
        )
        for ((segments, selected) in refused) {
            assertFailsWith<IllegalArgumentException>("$selected in $segments") {
                runComposeUiTest { setContent { MaterialTheme { NativeSegmentedControl(segments, selected, {}) } } }
            }
        }
    }

    @Test
    fun twoAndFiveSegmentsAreShown() {
        for (count in listOf(2, 5)) runComposeUiTest {
            val calls = mutableListOf<String>()
            setContent {
                MaterialTheme { NativeSegmentedControl(List(count) { NativeSegment("id$it", "Day $it") }, "id0", { calls += it }) }
            }
            onAllNodes(isSelectable()).assertCountEquals(count)
            onNodeWithText("Day ${count - 1}").performClick()
            waitForIdle()
            assertEquals(listOf("id${count - 1}"), calls)
        }
    }

    @Test
    fun talkBackGetsEachSegmentOnceWithItsLabelAndWhetherItIsSelected() = runComposeUiTest {
        var enabled by mutableStateOf(true)
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, "light", {}, enabled = enabled) } }
        for (state in listOf(true, false)) {
            enabled = state
            waitForIdle()
            onAllNodes(isSelectable()).assertCountEquals(3)
            for (segment in Appearance) {
                onAllNodesWithText(segment.label).assertCountEquals(1)
                val config = onNodeWithText(segment.label).fetchSemanticsNode().config
                assertEquals(segment.id == "light", config[SemanticsProperties.Selected], segment.label)
                assertEquals(Role.RadioButton, config[SemanticsProperties.Role], segment.label)
                assertEquals(!enabled, SemanticsProperties.Disabled in config, segment.label)
            }
        }
    }

    @Test
    fun talkBackReadsTheSegmentsFromTheFirstToTheLastWhicheverIsSelected() = runComposeUiTest {
        var selected by mutableStateOf("system")
        setContent { MaterialTheme { NativeSegmentedControl(Appearance, selected, {}) } }
        for (segment in Appearance) {
            selected = segment.id
            waitForIdle()
            val nodes = onAllNodes(isSelectable()).fetchSemanticsNodes()
            assertEquals(Appearance.map { it.label }, nodes.map { it.config[SemanticsProperties.Text].single().text }, "$segment is selected")
        }
    }

    @Test
    fun theSelectedSegmentHasItsColourFromTheAppsMaterialTheme() = runComposeUiTest {
        setContent {
            MaterialTheme(lightColorScheme(secondaryContainer = SelectedFill)) {
                NativeSegmentedControl(Appearance, "light", {}, Modifier.padding(top = 200.dp).testTag("control"))
            }
        }
        val pixels = onNodeWithTag("control").captureToImage().toPixelMap()
        val filled = List(3) { segment -> pixels[pixels.width * (6 * segment + 1) / 18 + 4, pixels.height * 3 / 4] == SelectedFill }
        assertEquals(listOf(false, true, false), filled)
    }

    private val fontScales = listOf(1f, 2f)

    @Test
    fun everySegmentHasTheSameSizeAndIsAsWideAsTheWidestLabelNeeds() {
        for (fontScale in fontScales) runComposeUiTest {
            setContent { Themed(fontScale) { NativeSegmentedControl(Bookings + NativeSegment("all", "All my notes"), "all", {}) } }
            val sizes = onAllNodes(isSelectable()).fetchSemanticsNodes().map { it.size }
            assertTrue(sizes.maxOf { it.width } - sizes.minOf { it.width } <= 1, "$sizes")
            assertEquals(1, sizes.map { it.height }.distinct().size, "$sizes")
            assertTrue(sizes.first().height >= with(density) { 48.dp.roundToPx() }, "$sizes")
            for (label in listOf("Upcoming", "Completed", "All my notes")) assertEquals(1, assertLabelFits(label, "$fontScale").lineCount)
        }
    }

    @Test
    fun aLabelThatDoesNotFitWrapsAndTheWholeControlGrowsTaller() {
        val heights = fontScales.map { fontScale ->
            var height = 0
            runComposeUiTest {
                setContent {
                    Themed(fontScale) {
                        NativeSegmentedControl(
                            listOf(NativeSegment("all", "All"), NativeSegment("mine", "Only my own sessions")), "all", {}, Modifier.width(200.dp),
                        )
                    }
                }
                assertTrue(assertLabelFits("Only my own sessions", "$fontScale").lineCount > 1)
                val sizes = onAllNodes(isSelectable()).fetchSemanticsNodes().map { it.size.height }
                assertEquals(1, sizes.distinct().size, "$sizes")
                height = sizes.first()
            }
            height
        }
        assertTrue(heights[1] > heights[0], "$heights")
    }

    @Test
    fun aRowOfMinimumHeightGivesTheButtonTheHeightOfTheControl() {
        for (fontScale in fontScales) runComposeUiTest {
            setContent {
                Themed(fontScale) {
                    Row(Modifier.width(320.dp).height(IntrinsicSize.Min)) {
                        NativeSegmentedControl(Bookings, "upcoming", {}, Modifier.width(240.dp).fillMaxHeight().testTag("control"))
                        NativeButton("OK", {}, Modifier.width(80.dp).fillMaxHeight().testTag("button"))
                    }
                }
            }
            val control = onNodeWithTag("control").fetchSemanticsNode().size
            assertEquals(onNodeWithTag("button").fetchSemanticsNode().size.height, control.height, "$fontScale")
            for (segment in Bookings) assertLabelFits(segment.label, "$fontScale")
        }
    }

    @Test
    fun aColumnOfMaximumWidthIsAsWideAsTheControl() {
        for (fontScale in fontScales) runComposeUiTest {
            setContent {
                Themed(fontScale) {
                    Column {
                        NativeSegmentedControl(Bookings, "upcoming", {}, Modifier.testTag("free"))
                        Column(Modifier.width(IntrinsicSize.Max)) {
                            NativeSegmentedControl(Bookings, "upcoming", {}, Modifier.fillMaxWidth().testTag("filled"))
                        }
                    }
                }
            }
            fun size(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().size
            assertEquals(size("free"), size("filled"), "$fontScale")
        }
    }

    @Test
    fun theReportedHeightForAWidthIsTheHeightAtThatWidth() {
        for (fontScale in fontScales) for (segments in listOf(Bookings, Appearance)) for (width in listOf(160, 272, 400)) runComposeUiTest {
            val asked = Asked()
            setContent {
                Themed(fontScale) { Asking(asked, width) { NativeSegmentedControl(segments, segments[0].id, {}, Modifier.testTag("control")) } }
            }
            asked.assertMatches(onNodeWithTag("control").fetchSemanticsNode().size.height, "${segments.size} at $fontScale, $width wide")
            for (segment in segments) assertLabelFits(segment.label, "$fontScale, $width wide")
        }
    }

    private fun ComposeUiTest.assertLabelFits(label: String, case: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        val text = onNodeWithText(label, useUnmergedTree = true)
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1), case)
        assertTrue(!layout.didOverflowHeight, "$case: $label")
        for (line in 0 until layout.lineCount) {
            assertTrue(abs(layout.getLineRight(line) - layout.getLineLeft(line)) <= layout.size.width + 1, "$case: line $line of $label")
        }
        val segment = onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        val bounds = text.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.top >= segment.top && bounds.bottom <= segment.bottom, "$case: $bounds in $segment")
        assertTrue(bounds.left >= segment.left && bounds.right <= segment.right, "$case: $bounds in $segment")
        return layout
    }
}
