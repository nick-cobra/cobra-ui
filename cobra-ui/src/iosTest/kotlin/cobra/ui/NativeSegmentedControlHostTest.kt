package cobra.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGPointMake
import platform.Foundation.valueForKey
import platform.UIKit.UIAction
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UILabel
import platform.UIKit.UILargeContentViewerInteraction
import platform.UIKit.UISegmentedControl
import platform.UIKit.UISemanticContentAttributeForceLeftToRight
import platform.UIKit.UISemanticContentAttributeForceRightToLeft
import platform.UIKit.UIView
import platform.UIKit.convertPoint
import platform.UIKit.interactions
import platform.darwin.NSObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val Appearance = listOf(NativeSegment("system", "System"), NativeSegment("light", "Light"), NativeSegment("dark", "Dark"))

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

/** `UISegmentedControl.noSegment` in Swift. */
private const val NO_SEGMENT = -1L

@OptIn(ExperimentalForeignApi::class, ExperimentalTestApi::class)
class NativeSegmentedControlHostTest {
    /** What UIKit does on a tap: it moves the selection itself, and sends the event only if the selection moved. */
    private fun UISegmentedControl.tap(index: Int) {
        if (selectedSegmentIndex == index.toLong()) return
        selectedSegmentIndex = index.toLong()
        sendActionsForControlEvents(UIControlEventValueChanged)
    }

    private val UISegmentedControl.labels: List<String?>
        get() = List(numberOfSegments.toInt()) { titleForSegmentAtIndex(it.toULong()) }

    private val UISegmentedControl.selectedLabel: String? get() = titleForSegmentAtIndex(selectedSegmentIndex.toULong())

    @Test
    fun aTapReportsAnotherSegmentOnceAndTheSelectedOneNever() {
        var selected by mutableStateOf("system")
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(Appearance, selected, { calls += it; selected = it }) }) {
            val control = segmentedControls.single()
            assertEquals(0, control.selectedSegmentIndex)
            control.tap(0)
            // Even an event that UIKit would not send is no tap on another segment.
            control.sendActionsForControlEvents(UIControlEventValueChanged)
            settle()
            assertEquals(emptyList(), calls)
            control.tap(2)
            control.sendActionsForControlEvents(UIControlEventValueChanged)
            settle()
            assertEquals(listOf("dark"), calls)
            assertEquals(2, control.selectedSegmentIndex)
            control.tap(2)
            settle()
            assertEquals(listOf("dark"), calls)
        }
    }

    @Test
    fun theSelectionGoesBackUnlessTheAppTakesIt() {
        var selected by mutableStateOf("light")
        var takes = false
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(Appearance, selected, { calls += it; if (takes) selected = it }) }) {
            val control = segmentedControls.single()
            repeat(2) {
                control.tap(2)
                settle()
                assertEquals(1, control.selectedSegmentIndex, "the app kept its selection")
            }
            assertEquals(listOf("dark", "dark"), calls)
            takes = true
            control.tap(2)
            settle()
            assertEquals(2, control.selectedSegmentIndex, "the app took the new selection")
            selected = "system"
            settle()
            assertEquals(0, control.selectedSegmentIndex, "the app chose another segment itself")
            assertEquals(3, calls.size, "only a tap is reported")
        }
    }

    @Test
    fun withoutASelectionNoSegmentIsSelected() {
        for (enabled in listOf(true, false)) {
            val calls = mutableListOf<String>()
            buttonWindow({ NativeSegmentedControl(Appearance, null, { calls += it }, enabled = enabled) }) {
                val control = segmentedControls.single()
                assertEquals(NO_SEGMENT, control.selectedSegmentIndex, "enabled: $enabled")
                assertEquals(Appearance.map { it.label }, control.labels)
                assertEquals(enabled, control.enabled)
                // UIKit would not send this event, because nothing is chosen.
                control.sendActionsForControlEvents(UIControlEventValueChanged)
                settle()
                assertEquals(NO_SEGMENT, control.selectedSegmentIndex, "enabled: $enabled")
                assertEquals(emptyList(), calls, "enabled: $enabled")
            }
        }
    }

    @Test
    fun aDisabledControlWithoutASelectionCallsNothingAndKeepsNone() {
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(Appearance, null, { calls += it }, enabled = false) }) {
            val control = segmentedControls.single()
            control.tap(2)
            settle()
            assertEquals(emptyList(), calls)
            assertEquals(NO_SEGMENT, control.selectedSegmentIndex)
        }
    }

    @Test
    fun theFirstTapIsReportedOnceAndNothingStaysSelectedUnlessTheAppTakesIt() {
        var selected by mutableStateOf<String?>(null)
        var takes = false
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(Appearance, selected, { calls += it; if (takes) selected = it }) }) {
            val control = segmentedControls.single()
            for (count in 1..2) {
                control.tap(2)
                settle()
                assertEquals(NO_SEGMENT, control.selectedSegmentIndex, "the app kept no selection")
                assertEquals(List(count) { "dark" }, calls)
            }
            takes = true
            repeat(2) {
                control.tap(2)
                settle()
                assertEquals(2, control.selectedSegmentIndex, "the app took the selection")
                assertEquals(List(3) { "dark" }, calls, "a tap on the selected segment is not reported")
            }
        }
    }

    @Test
    fun aChangeToNoSelectionAndBackIsShownAndNotReported() {
        var selected by mutableStateOf<String?>("light")
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(Appearance, selected, { calls += it }) }) {
            val control = segmentedControls.single()
            for (next in listOf("light", null, "light", null, "dark")) {
                selected = next
                settle()
                assertEquals(Appearance.indexOfFirst { it.id == next }.toLong(), control.selectedSegmentIndex, "$next")
            }
            assertEquals(emptyList(), calls)
        }
    }

    @Test
    fun anEventWithNoSelectedSegmentReportsNothingAndTheSelectionComesBack() {
        for (enabled in listOf(true, false)) {
            val calls = mutableListOf<String>()
            buttonWindow({ NativeSegmentedControl(Appearance, "light", { calls += it }, enabled = enabled) }) {
                val control = segmentedControls.single()
                control.tap(-1)
                settle()
                assertEquals(1, control.selectedSegmentIndex, "enabled: $enabled")
                assertEquals(emptyList(), calls, "enabled: $enabled")
            }
        }
    }

    @Test
    fun everyChangeUpdatesTheSameControlAndKeepsTheSelectionOnItsId() {
        var segments by mutableStateOf(Appearance)
        var selected by mutableStateOf("light")
        var enabled by mutableStateOf(true)
        val calls = mutableListOf<String>()
        var callback by mutableStateOf<(String) -> Unit>({ calls += "first $it" })
        buttonWindow({ NativeSegmentedControl(segments, selected, callback, enabled = enabled) }) {
            val control = segmentedControls.single()
            fun check(step: String) {
                settle()
                assertEquals(control, segmentedControls.single(), "$step replaced the control")
                assertEquals(segments.map { it.label }, control.labels, step)
                assertEquals(segments.single { it.id == selected }.label, control.selectedLabel, step)
                assertEquals(enabled, control.enabled, step)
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
            assertEquals(2uL, control.numberOfSegments)
            selected = "light"
            segments = segments.reversed() + NativeSegment("system", "System")
            check("everything together")
            enabled = false
            check("disabled")
            enabled = true
            check("enabled")
            control.tap(2)
            settle()
            callback = { calls += "second $it" }
            settle()
            control.tap(1)
            check("callback")
            assertEquals(listOf("first system", "second dark"), calls)
        }
    }

    private val NSObject.identifierForTests: String? get() = valueForKey("accessibilityIdentifier") as String?

    private val UISegmentedControl.actions: List<UIAction?> get() = List(numberOfSegments.toInt()) { actionForSegmentAtIndex(it.toULong()) }

    private fun UISegmentedControl.labelsFromTheLeft(): List<UILabel> = withDescendants().filterIsInstance<UILabel>()
        .sortedBy { label -> label.convertPoint(CGPointMake(0.0, 0.0), toView = this).useContents { x } }

    /**
     * The identifier of each segment in order, where UIKit takes it from: the action of the segment from iOS 26, and its view
     * before that. UIKit makes the elements with these identifiers on demand, for a UI test or a screen reader. This test
     * runs without either.
     */
    private fun UISegmentedControl.tags(mirrored: Boolean): List<String?> {
        if (isIos26OrLater()) return actions.map { it?.identifierForTests }
        val fromTheLeft = labelsFromTheLeft().map { it.superview!!.identifierForTests }
        return if (mirrored) fromTheLeft.reversed() else fromTheLeft
    }

    @Test
    fun eachSegmentHasItsOwnTagInBothDirectionsAfterEveryChange() {
        var segments by mutableStateOf(Appearance)
        var selected by mutableStateOf<String?>(null)
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(segments, selected, { calls += it; selected = it }) }) {
            val control = segmentedControls.single()
            fun check(mirrored: Boolean, step: String) {
                val leftmost = if (mirrored) segments.last() else segments.first()
                assertEquals(leftmost.label, control.labelsFromTheLeft().first().text, "$step, mirrored $mirrored")
                assertEquals(segments.map { it.testTag }, control.tags(mirrored), "$step, mirrored $mirrored")
            }
            fun turn(mirrored: Boolean) {
                control.semanticContentAttribute =
                    if (mirrored) UISemanticContentAttributeForceRightToLeft else UISemanticContentAttributeForceLeftToRight
                settle()
            }
            settle()
            if (isIos26OrLater()) assertEquals(listOf(null, null, null), control.actions, "a control that never had a tag has no actions")
            val sameLabels = Tagged.map { it.copy(label = "Same") }
            val changes = listOf(Appearance) + TaggedChanges + listOf(sameLabels, Tagged.take(1) + Appearance.drop(1), Appearance)
            for (mirrored in listOf(false, true)) {
                for ((index, change) in changes.withIndex()) {
                    selected = null
                    calls.clear()
                    segments = change
                    settle()
                    turn(mirrored)
                    check(mirrored, "change $index")
                    control.tap(1)
                    settle()
                    assertEquals(listOf(change[1].id), calls, "change $index")
                    assertEquals(1, control.selectedSegmentIndex, "change $index")
                    check(mirrored, "change $index, after a tap")
                }
            }
            segments = Tagged
            settle()
            for (mirrored in listOf(false, true, false)) {
                turn(mirrored)
                check(mirrored, "only the direction changed")
            }
        }
    }

    /** As if a later UIKit drew something else in the control. From iOS 26 the tags do not depend on the views. */
    @Test
    fun noSegmentKeepsATagWhenItsViewsCannotBeMatched() {
        if (isIos26OrLater()) return
        var selected by mutableStateOf("light")
        buttonWindow({ NativeSegmentedControl(Tagged, selected, { selected = it }) }) {
            val control = segmentedControls.single()
            settle()
            assertEquals(Tagged.map { it.testTag }, control.tags(mirrored = false))
            val unknown = UIView().apply { addSubview(UILabel()) }
            control.addSubview(unknown)
            control.setNeedsLayout()
            settle()
            assertEquals(listOf(null), control.subviews.map { (it as UIView).identifierForTests }.distinct())
            control.tap(2)
            settle()
            assertEquals("dark", selected)
            unknown.removeFromSuperview()
            control.setNeedsLayout()
            settle()
            assertEquals(Tagged.map { it.testTag }, control.tags(mirrored = false))
        }
    }

    @Test
    fun aDisabledControlCallsNothingAndKeepsItsSelection() {
        val calls = mutableListOf<String>()
        buttonWindow({ NativeSegmentedControl(Appearance, "light", { calls += it }, enabled = false) }) {
            val control = segmentedControls.single()
            assertFalse(control.enabled)
            control.tap(2)
            settle()
            assertEquals(emptyList(), calls)
            assertEquals(1, control.selectedSegmentIndex)
        }
    }

    @Test
    fun anEventKeptFromAMountedControlCallsNothingAfterItsRemoval() {
        var shown by mutableStateOf(true)
        val calls = mutableListOf<String>()
        buttonWindow({ if (shown) NativeSegmentedControl(Appearance, "light", { calls += it }) }) {
            val control = segmentedControls.single()
            val kept = buildList<UIAction> { control.enumerateEventHandlers { action, _, _, _, _ -> action?.let(::add) } }.single()
            control.selectedSegmentIndex = 2
            control.sendAction(kept)
            assertEquals(listOf("dark"), calls, "the kept event is the one a tap sends")
            shown = false
            settle()
            assertTrue(segmentedControls.isEmpty())
            control.selectedSegmentIndex = 0
            control.sendAction(kept)
            control.sendActionsForControlEvents(UIControlEventValueChanged)
            assertEquals(listOf("dark"), calls)
        }
    }

    /** What UIKit asks while a finger rests on the control. Only a UI test can see the viewer itself. */
    private fun UISegmentedControl.largeContentTitleAt(point: CValue<CGPoint>): String? {
        val around = superview!!
        val interaction = around.interactions.filterIsInstance<UILargeContentViewerInteraction>().single()
        return interaction.delegate!!.largeContentViewerInteraction(interaction, itemAtPoint = point)?.largeContentTitle()
    }

    @Test
    fun theLargeContentViewerGetsTheLabelUnderTheFinger() {
        for (enabled in listOf(true, false)) for (mirrored in listOf(false, true)) {
            buttonWindow({ NativeSegmentedControl(Appearance, "light", {}, enabled = enabled) }) {
                val control = segmentedControls.single()
                if (mirrored) control.semanticContentAttribute = UISemanticContentAttributeForceRightToLeft
                settle()
                val centres = control.withDescendants().filterIsInstance<UILabel>().associate { label ->
                    label.text to label.convertPoint(label.bounds.useContents { CGPointMake(size.width / 2, size.height / 2) }, toView = control.superview)
                }
                val order = Appearance.map { it.label }.let { if (mirrored) it.reversed() else it }
                assertEquals<List<String?>>(order, centres.keys.sortedBy { centres.getValue(it).useContents { x } }, "mirrored $mirrored")
                for ((label, centre) in centres) assertEquals(label, control.largeContentTitleAt(centre), "enabled $enabled, mirrored $mirrored")
                assertNull(control.largeContentTitleAt(CGPointMake(-1.0, 10.0)))
                assertNull(control.largeContentTitleAt(CGPointMake(control.widthInPoints, 10.0)))
            }
        }
    }

    @Test
    fun twoAndFiveSegmentsAreShown() {
        for (count in listOf(2, 5)) {
            val segments = List(count) { NativeSegment("id$it", "Day $it") }
            val calls = mutableListOf<String>()
            buttonWindow({ NativeSegmentedControl(segments, "id0", { calls += it }) }) {
                val control = segmentedControls.single()
                assertEquals(segments.map { it.label }, control.labels)
                control.tap(count - 1)
                assertEquals(listOf("id${count - 1}"), calls)
            }
        }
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
                runComposeUiTest { setContent { NativeSegmentedControl(segments, selected, {}) } }
            }
        }
    }
}
