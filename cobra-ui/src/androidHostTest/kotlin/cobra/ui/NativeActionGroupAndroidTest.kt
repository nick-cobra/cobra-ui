package cobra.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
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
        var created = 0
        val remembered = mutableMapOf<String, Int>()

        @Composable
        fun Action(name: String, label: String) {
            remembered[name] = remember { ++created }
            NativeButton(label, {}, Modifier.testTag(name))
        }
        setContent {
            Themed(fontScale) {
                NativeActionGroup(Modifier.width(width)) {
                    Action("first", "Report")
                    Action("second", label)
                }
            }
        }
        fun check(stacked: Boolean, case: String) {
            waitForIdle()
            assertEquals(stacked, isStacked(), case)
            assertEquals(mapOf("first" to 1, "second" to 2), remembered, case)
            for (each in listOf("Report", label)) assertLabelFits(each, case)
            if (!stacked) assertEquals(listOf(1, 1), listOf("Report", label).map { textLayout(it).lineCount }, case)
        }
        check(stacked = false, "default")
        label = "Complete this job today"
        check(stacked = true, "longer label")
        label = "Complete job"
        check(stacked = false, "short label again")
        fontScale = 2f
        check(stacked = true, "larger text")
        fontScale = 1f
        check(stacked = false, "default text again")
        width = 150.dp
        check(stacked = true, "narrower")
        width = 300.dp
        check(stacked = false, "default width again")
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
            assertEquals(size("one"), size("three"), "side by side at $fontScale")
            assertTrue(isStacked())
            assertEquals(size("first").height + size("second").height + 24, size("narrow").height, "stacked at $fontScale")
            assertLabelFits("Complete this job today", "stacked at $fontScale")
        }
    }

    @Test
    fun talkBackReadsTheActionsInTheDeclaredOrder() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        for (direction in LayoutDirection.entries) for ((width, stacked) in listOf(600 to false, 200 to true)) runComposeUiTest {
            var view: View? = null
            setContent {
                view = LocalView.current
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Themed(1f) { Buttons(Modifier.width(width.dp)) }
                }
            }
            val case = "$direction, $width wide"
            assertEquals(stacked, size("one").width == width * 2, case)
            assertReadInOrder(view!!, case)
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
                        NativeActionGroup(Modifier.width(width.dp)) {
                            // Side by side, the button of the first action is below everything in the second.
                            Box(Modifier.semantics { isTraversalGroup = true }.testTag("first").height(200.dp)) {
                                NativeButton("Report", {}, Modifier.align(Alignment.BottomStart).testTag("one"))
                            }
                            Column(Modifier.semantics { isTraversalGroup = true }.testTag("second")) {
                                if (parts == 2) Text("Not finished", Modifier.testTag("two"))
                                NativeButton("Complete job", {}, Modifier.testTag(if (parts == 2) "three" else "two"))
                            }
                        }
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
        for (direction in LayoutDirection.entries) for ((width, stacked) in listOf(600 to false, 200 to true)) runComposeUiTest {
            var inputMode: InputModeManager? = null
            setContent {
                inputMode = LocalInputModeManager.current
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Themed(1f) {
                        Column {
                            NativeButton("Before", {}, Modifier.testTag("before"))
                            Buttons(Modifier.width(width.dp))
                            NativeButton("After", {}, Modifier.testTag("after"))
                        }
                    }
                }
            }
            val case = "$direction, $width wide"
            assertEquals(stacked, size("one").width == width * 2, case)
            // A button takes no focus while the screen is being touched.
            assertTrue(runOnIdle { inputMode!!.requestInputMode(InputMode.Keyboard) }, case)
            assertEquals(InputMode.Keyboard, inputMode!!.inputMode, case)
            onNodeWithTag("before").requestFocus()
            fun focused() = onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.TestTag]
            assertEquals("before", focused(), case)
            for (name in listOf("one", "two", "three", "after")) {
                onNode(isFocused()).performKeyInput { pressKey(Key.Tab) }
                assertEquals(name, focused(), case)
            }
        }
    }

    /** The second is an app's own Android button. */
    @Composable
    private fun Buttons(modifier: Modifier) = NativeActionGroup(modifier) {
        NativeButton("Report", {}, Modifier.testTag("one"))
        OutlinedButton({}, Modifier.testTag("two")) { Text("Assign") }
        NativeButton("Complete job", {}, Modifier.testTag("three"))
    }

    /** TalkBack goes through the elements with these [tags] in this order. */
    private fun ComposeUiTest.assertReadInOrder(view: View, case: String, tags: List<String> = listOf("one", "two", "three")) {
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

@Composable
private fun Themed(fontScale: Float, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
        MaterialTheme(content = content)
    }
}
