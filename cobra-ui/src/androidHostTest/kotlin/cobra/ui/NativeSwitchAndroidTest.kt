package cobra.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val Primary = Color(0xFF7A1FA2)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeSwitchAndroidTest {
    private fun ComposeUiTest.wifi() = onNodeWithContentDescription("Wi-Fi")

    @Test
    fun aTapAndASidewaysDragEachReportTheNewValueOnce() = runComposeUiTest {
        var checked by mutableStateOf(false)
        val calls = mutableListOf<Boolean>()
        setContent {
            Box(Modifier.testTag("around")) { NativeSwitch(checked, { calls += it; checked = it }, contentDescription = "Wi-Fi") }
        }
        onNodeWithTag("around").assertHeightIsAtLeast(48.dp)
        wifi().assertIsOff().performTouchInput { click() }
        wifi().assertIsOn()
        assertEquals(listOf(true), calls)
        wifi().performTouchInput { swipe(Offset(width * 0.75f, centerY), Offset(width * 0.25f, centerY)) }
        wifi().assertIsOff()
        assertEquals(listOf(true, false), calls)
    }

    @Test
    fun aDragThatEndsOutsideTheSwitchReportsTheSideItWentTo() {
        for (direction in LayoutDirection.entries) runComposeUiTest {
            var checked by mutableStateOf(false)
            val calls = mutableListOf<Boolean>()
            setContent {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Box(Modifier.padding(100.dp)) {
                        NativeSwitch(checked, { checked = it; calls += it }, contentDescription = "Wi-Fi")
                    }
                }
            }
            val on = if (direction == LayoutDirection.Ltr) 1 else -1
            for (side in listOf(on, on, -on, -on)) {
                wifi().performTouchInput { swipe(center, center + Offset(side * width * 2f, 0f)) }
            }
            assertEquals(listOf(true, false), calls, "$direction")
        }
    }

    @Test
    fun aDragThatComesBackToItsStartReportsNothing() = runComposeUiTest {
        val calls = mutableListOf<Boolean>()
        setContent { Box(Modifier.padding(100.dp)) { NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi") } }
        for (side in listOf(1, -1)) {
            wifi().performTouchInput { down(center) }
            // One by one, because moves sent together arrive as one.
            for (step in listOf(side, side, -side, -side)) {
                wifi().performTouchInput { moveBy(Offset(step * width / 2f, 0f)) }
                waitForIdle()
            }
            wifi().performTouchInput { up() }
        }
        waitForIdle()
        assertEquals(emptyList(), calls)
    }

    @Test
    fun aDragThatOnlyShowsAsTheFingerLiftsReportsTheSideItWentTo() = runComposeUiTest {
        var checked by mutableStateOf(true)
        val calls = mutableListOf<Boolean>()
        setContent {
            Box(Modifier.padding(100.dp)) {
                NativeSwitch(checked, { checked = it; calls += it }, contentDescription = "Wi-Fi")
            }
        }
        for (side in listOf(1, -1, -1, 1)) {
            wifi().performTouchInput { down(centerLeft + Offset(width * (1 - side) / 2f, 0f)) }
            wifi().performTouchInput {
                updatePointerBy(0, Offset(side * width * 0.9f, 0f))
                up()
            }
            waitForIdle()
        }
        assertEquals(listOf(false, true), calls)
    }

    @Test
    fun aVerticalDragThatOnlyShowsAsTheFingerLiftsReportsNothing() = runComposeUiTest {
        val calls = mutableListOf<Boolean>()
        setContent { NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi") }
        wifi().performTouchInput { down(topCenter + Offset(0f, 1f)) }
        wifi().performTouchInput {
            updatePointerBy(0, Offset(0f, height * 0.9f))
            up()
        }
        waitForIdle()
        assertEquals(emptyList(), calls)
    }

    @Test
    fun theSwitchWorksWhenTheCallbackComesAndGoes() = runComposeUiTest {
        val calls = mutableListOf<Boolean>()
        var callback by mutableStateOf<((Boolean) -> Unit)?>(null)
        setContent { NativeSwitch(false, callback, contentDescription = "Wi-Fi") }
        onAllNodes(isToggleable()).assertCountEquals(0)
        callback = { calls += it }
        wifi().performTouchInput { click() }
        assertEquals(listOf(true), calls)
        callback = null
        onAllNodes(isToggleable()).assertCountEquals(0)
    }

    @Test
    fun aCancelledDragReportsNothing() = runComposeUiTest {
        val calls = mutableListOf<Boolean>()
        setContent { NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi") }
        wifi().performTouchInput { down(center) }
        repeat(2) {
            wifi().performTouchInput { moveBy(Offset(width / 2f, 0f)) }
            waitForIdle()
        }
        wifi().performTouchInput { cancel() }
        waitForIdle()
        assertEquals(emptyList(), calls)
    }

    @Test
    fun theTouchSizeStaysWhenTheAppTurnsOffMaterialsMinimum() = runComposeUiTest {
        var size = IntSize.Zero
        setContent {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Box(Modifier.onSizeChanged { size = it }) { NativeSwitch(true, {}, contentDescription = "Wi-Fi") }
            }
        }
        waitForIdle()
        assertTrue(size.height >= with(density) { 48.dp.roundToPx() }, "$size")
    }

    @Test
    fun theSwitchKeepsTheValueOfTheApp() = runComposeUiTest {
        val calls = mutableListOf<Boolean>()
        setContent { NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi") }
        wifi().performTouchInput { click() }.assertIsOff()
        wifi().performTouchInput { click() }.assertIsOff()
        assertEquals(listOf(true, true), calls)
    }

    @Test
    fun aNewValueStateAndCallbackAreUsed() = runComposeUiTest {
        var checked by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        var name by mutableStateOf("first")
        val calls = mutableListOf<String>()
        setContent {
            val current = name
            NativeSwitch(checked, { calls += "$current $it" }, enabled = enabled, contentDescription = "Wi-Fi")
        }
        checked = true
        name = "second"
        wifi().assertIsOn().performClick()
        assertEquals(listOf("second false"), calls)
        enabled = false
        wifi().assertIsNotEnabled().performClick()
        assertEquals(1, calls.size)
        enabled = true
        wifi().assertIsEnabled()
    }

    @Test
    fun anActionKeptFromARemovedSwitchCallsNothing() = runComposeUiTest {
        var shown by mutableStateOf(true)
        val calls = mutableListOf<Boolean>()
        setContent { if (shown) NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi") }
        val kept = wifi().fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        runOnIdle { kept() }
        assertEquals(listOf(true), calls)
        shown = false
        waitForIdle()
        runOnIdle { kept() }
        assertEquals(1, calls.size)
    }

    @Test
    fun theColoursAreThoseOfTheMaterialTheme() = runComposeUiTest {
        setContent {
            MaterialTheme(lightColorScheme(primary = Primary)) {
                // Below the title bar of the test's activity.
                Column(Modifier.padding(top = 120.dp)) {
                    NativeSwitch(true, {}, Modifier.testTag("on"), contentDescription = "On")
                    NativeSwitch(false, {}, Modifier.testTag("off"), contentDescription = "Off")
                }
            }
        }
        fun primaryPixels(tag: String): Int {
            val pixels = onNodeWithTag(tag).captureToImage().toPixelMap()
            return (0 until pixels.width).sumOf { x -> (0 until pixels.height).count { pixels[x, it] == Primary } }
        }
        assertTrue(primaryPixels("on") > 100)
        assertEquals(0, primaryPixels("off"))
    }

    @Test
    fun aDownwardDragScrollsAndChangesNothing() = runComposeUiTest {
        val scroll = ScrollState(0)
        val calls = mutableListOf<Boolean>()
        setContent {
            Column(Modifier.verticalScroll(scroll)) {
                Spacer(Modifier.height(400.dp))
                NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi")
                Spacer(Modifier.height(1200.dp))
            }
        }
        wifi().performTouchInput { swipe(center, center - Offset(0f, 300f)) }
        wifi().assertIsOff()
        assertTrue(scroll.value > 100, "scrolled ${scroll.value}")
        assertEquals(emptyList(), calls)
        // So fast that its first move passes the slop in both directions.
        val before = scroll.value
        wifi().performTouchInput { down(center) }
        repeat(3) {
            wifi().performTouchInput { moveBy(Offset(60f, -100f)) }
            waitForIdle()
        }
        wifi().performTouchInput { up() }
        waitForIdle()
        assertTrue(scroll.value > before + 100, "scrolled from $before to ${scroll.value}")
        assertEquals(emptyList(), calls)
    }

    @Test
    fun aSwitchOnItsOwnIsOneElementAndNeedsALabel() {
        runComposeUiTest {
            setContent { NativeSwitch(true, {}, contentDescription = "Wi-Fi") }
            onAllNodesWithContentDescription("Wi-Fi").assertCountEquals(1)
            onAllNodes(isToggleable()).assertCountEquals(1)
            assertEquals(Role.Switch, wifi().fetchSemanticsNode().config[SemanticsProperties.Role])
        }
        for (label in listOf(null, "", " ")) {
            assertFailsWith<IllegalArgumentException>("$label") {
                runComposeUiTest { setContent { NativeSwitch(true, {}, contentDescription = label) } }
            }
        }
    }

    @Test
    fun aRowIsOneElementWithItsSwitch() = runComposeUiTest {
        var checked by mutableStateOf(false)
        val calls = mutableListOf<Boolean>()
        setContent {
            Row(
                Modifier.testTag("row").fillMaxWidth()
                    .toggleable(checked, role = Role.Switch) { calls += it; checked = it }.padding(16.dp),
            ) {
                Text("Wi-Fi", Modifier.weight(1f))
                NativeSwitch(checked, onCheckedChange = null, contentDescription = "Not used")
            }
        }
        onAllNodes(isToggleable()).assertCountEquals(1)
        onAllNodesWithContentDescription("Not used", useUnmergedTree = true).assertCountEquals(0)
        // On the switch, at the end of the row.
        onNodeWithTag("row").assertIsOff().performTouchInput { down(Offset(width - 80f, centerY)); up() }
        onNodeWithTag("row").assertIsOn()
        assertEquals(listOf(true), calls)
    }
}
