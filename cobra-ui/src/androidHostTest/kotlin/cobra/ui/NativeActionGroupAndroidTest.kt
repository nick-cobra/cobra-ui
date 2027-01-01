package cobra.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val TRAVERSAL_BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeActionGroupAndroidLayoutTest : NativeActionGroupLayoutTest()

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeActionGroupAndroidTest {
    @Test
    fun aLongerLabelOrLargerTextStacksTheSameActionsAndTheOppositePutsThemBack() = runComposeUiTest {
        var label by mutableStateOf("Complete job")
        var fontScale by mutableStateOf(1f)
        var width by mutableStateOf(300.dp)
        var fills by mutableStateOf(false)
        var created = 0
        val remembered = mutableMapOf<String, Int>()

        @Composable
        fun Action(name: String, label: String, modifier: Modifier = Modifier) {
            remembered[name] = remember { ++created }
            NativeButton(label, {}, modifier.testTag(name))
        }
        setContent {
            Themed(fontScale) {
                NativeActionGroup(Modifier.width(width)) {
                    Action("first", "Report")
                    Action("second", label, if (fills) Modifier.fillRemainingWidth() else Modifier)
                }
            }
        }
        fun buttons() = listOf("first", "second").map { onNodeWithTag(it).fetchSemanticsNode().id }
        val first = buttons()
        fun check(stacked: Boolean, case: String) {
            waitForIdle()
            assertEquals(first, buttons(), "$case: another button")
            assertEquals(stacked, isStacked(), case)
            assertEquals(fills && !stacked, size("first").width < size("second").width, case)
            assertEquals(mapOf("first" to 1, "second" to 2), remembered, case)
            for (each in listOf("Report", label)) assertLabelFits(each, case)
            if (!stacked) assertEquals(listOf(1, 1), listOf("Report", label).map { textLayout(it).lineCount }, case)
        }
        for (marked in listOf(false, true, false)) {
            fills = marked
            check(stacked = false, "default, marked: $marked")
            label = "Complete this job before today"
            check(stacked = true, "longer label, marked: $marked")
            label = "Complete job"
            check(stacked = false, "short label again, marked: $marked")
            fontScale = 2f
            check(stacked = true, "larger text, marked: $marked")
            fontScale = 1f
            check(stacked = false, "default text again, marked: $marked")
            width = 150.dp
            check(stacked = true, "narrower, marked: $marked")
            width = 300.dp
            check(stacked = false, "default width again, marked: $marked")
        }
    }

    @Test
    fun aParentThatAsksGetsTheSizeTheGroupThenHas() {
        for (fontScale in listOf(1f, 2f)) runComposeUiTest {
            setContent {
                Themed(fontScale) {
                    Column {
                        Column(Modifier.width(IntrinsicSize.Max).testTag("widest")) { Buttons(Modifier.testTag("in widest")) }
                        Column(Modifier.width(200.dp).height(IntrinsicSize.Min).testTag("narrow")) {
                            NativeActionGroup(Modifier.testTag("in narrow")) {
                                NativeButton("Report", {}, Modifier.testTag("first"))
                                NativeButton("Complete this job today", {}, Modifier.testTag("second"))
                            }
                        }
                    }
                }
            }
            for (parent in listOf("widest", "narrow")) assertEquals(size(parent), size("in $parent"), "$parent at $fontScale")
            assertEquals(size("one").height, size("in widest").height, "side by side at $fontScale")
            assertEquals(size("one"), size("two"), "side by side at $fontScale")
            assertEquals(size("one"), size("three"), "side by side at $fontScale")
            assertTrue(isStacked())
            assertEquals(size("first").height + size("second").height + 24, size("narrow").height, "stacked at $fontScale")
            assertLabelFits("Complete this job today", "stacked at $fontScale")
        }
    }

    @Test
    fun buttonsAreSideBySideWhenTheWidestHasItsLabelOnOneLineAndStackedOnePixelBelow() {
        for (fontScale in listOf(1f, 2f)) runComposeUiTest {
            // In pixels. Without it, each button is alone.
            var width by mutableStateOf<Int?>(null)
            var filling by mutableStateOf<String?>(null)
            setContent {
                Themed(fontScale) {
                    when (val set = width) {
                        null -> Column { for (name in threeButtons) Action(name) }
                        else -> Buttons(Modifier.requiredWidth(with(LocalDensity.current) { set.toDp() }), filling = filling)
                    }
                }
            }
            fun lines() = listOf("Report", "Assign", "Complete job").map { textLayout(it).lineCount }
            fun sizes() = threeButtons.map { size(it) }
            val alone = sizes()
            assertEquals(listOf(1, 1, 1), lines(), "alone at $fontScale")
            val widest = alone.maxOf { it.width }
            val fits = 3 * widest + 2 * 24

            width = fits
            waitForIdle()
            assertEquals(List(3) { IntSize(widest, alone.maxOf { it.height }) }, sizes(), "side by side at $fontScale")
            assertEquals(listOf(1, 1, 1), lines(), "side by side at $fontScale")
            width = fits - 1
            waitForIdle()
            assertEquals(alone.map { IntSize(fits - 1, it.height) }, sizes(), "stacked at $fontScale")

            filling = "three"
            val own = alone.sumOf { it.width } + 2 * 24
            assertTrue(own < fits, "at $fontScale")
            for (more in listOf(0, 40)) {
                width = own + more
                waitForIdle()
                val widths = alone.map { it.width }.let { it.dropLast(1) + (it.last() + more) }
                assertEquals(widths.map { IntSize(it, alone.maxOf { it.height }) }, sizes(), "the last fills, $more more at $fontScale")
                assertEquals(listOf(1, 1, 1), lines(), "the last fills, $more more at $fontScale")
            }
            width = own - 1
            waitForIdle()
            assertEquals(alone.map { IntSize(own - 1, it.height) }, sizes(), "stacked with a mark at $fontScale")
        }
    }

    @Test
    fun talkBackReadsTheActionsInTheDeclaredOrder() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        val groups = listOf(threeButtons, listOf("one", "three"), listOf("one", "text", "three"))
        for (names in groups) for (filling in listOf(null, names.last())) for (direction in LayoutDirection.entries)
            for ((width, stacked) in listOf(600 to false, 200 to true)) runComposeUiTest {
            var view: View? = null
            setContent {
                view = LocalView.current
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Themed(1f) { Buttons(Modifier.width(width.dp), names, filling) }
                }
            }
            val case = "$names, $filling fills, $direction, $width wide"
            waitForIdle()
            assertPlaces(names, stacked, width * 2, direction, case, filling)
            assertReadInOrder(view!!, case, names)
        }
    }

    @Test
    fun talkBackReadsContainersInTheDeclaredOrder() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        for (direction in LayoutDirection.entries) for ((width, stacked) in listOf(600 to false, 150 to true)) for (parts in 1..2) runComposeUiTest {
            var view: View? = null
            setContent {
                view = LocalView.current
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Themed(1f) {
                        Containers(Modifier.width(width.dp), parts)
                    }
                }
            }
            val case = "$direction, $width wide, $parts in the second"
            assertEquals(stacked, isStacked(), case)
            assertReadInOrder(view!!, case, listOf("one", "two", "three").take(1 + parts))
        }
    }

    @Test
    fun tabMovesTheKeyboardFocusInTheDeclaredOrder() {
        for (filling in listOf(null, "three")) assertTabOrder(threeButtons, listOf(600 to false, 200 to true)) { Buttons(it, filling = filling) }
    }

    @Test
    fun tabMovesTheKeyboardFocusThroughContainersInTheDeclaredOrder() {
        assertTabOrder(listOf("one", "two"), listOf(600 to false, 150 to true), first = "first") { Containers(it, partsInTheSecond = 1) }
    }

    /** Each width says if the group is stacked there. The [first] action then has the full width. */
    private fun assertTabOrder(
        names: List<String>,
        widths: List<Pair<Int, Boolean>>,
        first: String = names.first(),
        group: @Composable (Modifier) -> Unit,
    ) {
        for (direction in LayoutDirection.entries) for ((width, stacked) in widths) runComposeUiTest {
            var inputMode: InputModeManager? = null
            setContent {
                inputMode = LocalInputModeManager.current
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Themed(1f) {
                        Column {
                            NativeButton("Before", {}, Modifier.testTag("before"))
                            group(Modifier.width(width.dp))
                            NativeButton("After", {}, Modifier.testTag("after"))
                        }
                    }
                }
            }
            val case = "$direction, $width wide"
            assertEquals(stacked, size(first).width == width * 2, case)
            // A button takes no focus while the screen is being touched.
            assertTrue(runOnIdle { inputMode!!.requestInputMode(InputMode.Keyboard) }, case)
            assertEquals(InputMode.Keyboard, inputMode!!.inputMode, case)
            onNodeWithTag("before").requestFocus()
            fun focused() = onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.TestTag]
            assertEquals("before", focused(), case)
            for (name in names + "after") {
                onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
                assertEquals(name, focused(), case)
            }
        }
    }

    private val threeButtons = listOf("one", "two", "three")

    /** The place that each action was given. Material can draw a button smaller than that, and semantics has only what it draws. */
    private val places = mutableMapOf<String, Rect>()

    /** The second button is an app's own Android button. */
    @Composable
    private fun Action(name: String, place: Modifier = Modifier) {
        val modifier = place.testTag(name).onGloballyPositioned { places[name] = it.boundsInRoot() }
        when (name) {
            "one" -> NativeButton("Report", {}, modifier)
            "two" -> OutlinedButton({}, modifier) { Text("Assign") }
            "text" -> Text("Assign", modifier)
            else -> NativeButton("Complete job", {}, modifier)
        }
    }

    @Composable
    private fun Buttons(modifier: Modifier, names: List<String> = threeButtons, filling: String? = null) =
        NativeActionGroup(modifier) { for (name in names) Action(name, if (name == filling) Modifier.fillRemainingWidth() else Modifier) }

    /** Side by side, the button of the first action is below everything in the second. */
    @Composable
    private fun Containers(modifier: Modifier, partsInTheSecond: Int) = NativeActionGroup(modifier) {
        Box(Modifier.semantics { isTraversalGroup = true }.testTag("first").height(200.dp)) {
            NativeButton("Report", {}, Modifier.align(Alignment.BottomStart).testTag("one"))
        }
        Column(Modifier.semantics { isTraversalGroup = true }.testTag("second")) {
            if (partsInTheSecond == 2) Text("Not finished", Modifier.testTag("two"))
            NativeButton("Complete job", {}, Modifier.testTag(if (partsInTheSecond == 2) "three" else "two"))
        }
    }

    /** Where the actions of a group are that starts at the corner of the screen and is [width] pixels wide. */
    private fun assertPlaces(names: List<String>, stacked: Boolean, width: Int, direction: LayoutDirection, case: String, filling: String?) {
        val boxes = names.map { places.getValue(it) }
        assertEquals(0f, boxes.first().top, case)
        if (stacked) {
            for (box in boxes) assertEquals(0f to width.toFloat(), box.left to box.right, case)
            for ((upper, lower) in boxes.zipWithNext()) assertEquals(upper.bottom + 24, lower.top, case)
        } else {
            assertEquals(1, boxes.distinctBy { it.height to it.top }.size, "$case: $boxes")
            if (filling == null) assertEquals(1, boxes.distinctBy { it.width }.size, "$case: $boxes")
            else assertEquals(places.getValue(filling).width, width - 24 * (names.size - 1) - (names - filling).sumOf { places.getValue(it).width.toDouble() }.toFloat(), "$case: $boxes")
            val fromTheLeft = if (direction == LayoutDirection.Ltr) boxes else boxes.reversed()
            assertEquals(0f to width.toFloat(), fromTheLeft.first().left to fromTheLeft.last().right, case)
            for ((left, right) in fromTheLeft.zipWithNext()) assertTrue(right.left - left.right in 24f..25f, "$case: $boxes")
        }
    }

    /** TalkBack goes through the elements with these [tags] in this order. */
    private fun ComposeUiTest.assertReadInOrder(view: View, case: String, tags: List<String>) {
        val ids = tags.map { onNodeWithTag(it).fetchSemanticsNode().id }
        // Each element names the one that is read after it.
        val next = runOnIdle {
            val provider = view.accessibilityNodeProvider
            ids.map { id ->
                val info = provider.createAccessibilityNodeInfo(id)!!
                provider.addExtraDataToAccessibilityNodeInfo(id, info, TRAVERSAL_BEFORE, null)
                info.extras.getInt(TRAVERSAL_BEFORE, -1)
            }
        }
        assertEquals(ids.drop(1), next.dropLast(1), case)
        assertFalse(next.last() in ids, case)
    }

    private fun ComposeUiTest.size(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().size

    private fun ComposeUiTest.isStacked(): Boolean {
        val (first, second) = listOf("first", "second").map { onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        return second.top >= first.bottom
    }

    private fun ComposeUiTest.textLayout(label: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun ComposeUiTest.assertLabelFits(label: String, case: String) {
        val layout = textLayout(label)
        assertFalse(layout.didOverflowHeight, "$case: $label")
        val width = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().size.width
        for (line in 0 until layout.lineCount) {
            assertTrue(layout.getLineRight(line) - layout.getLineLeft(line) <= width + 1, "$case: line $line of $label is wider than $width")
        }
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1), "$case: $label")
        assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1), "$case: $label")
    }
}
