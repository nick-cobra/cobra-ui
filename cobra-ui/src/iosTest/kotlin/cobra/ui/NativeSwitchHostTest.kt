package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UISwitch
import platform.UIKit.UIView
import platform.UIKit.accessibilityLabel
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class NativeSwitchHostTest {
    private fun UIView.switches(): List<UISwitch> =
        listOfNotNull(this as? UISwitch) + subviews.flatMap { (it as UIView).switches() }

    private val ButtonWindow.switch: UISwitch get() = root.switches().single()

    /** What UIKit does for a touch: the switch has its new value when it sends the event. */
    private fun UISwitch.change() {
        setOn(!on, animated = false)
        sendActionsForControlEvents(UIControlEventValueChanged)
    }

    @Test
    fun aChangeIsReportedOnceAndTheSwitchKeepsTheValueOfTheApp() {
        var checked by mutableStateOf(false)
        var takes by mutableStateOf(true)
        val calls = mutableListOf<Boolean>()
        buttonWindow({
            NativeSwitch(checked, { calls += it; if (takes) checked = it }, contentDescription = "Wi-Fi")
        }) {
            switch.change()
            settle()
            assertEquals(listOf(true), calls)
            assertTrue(switch.on)
            takes = false
            settle()
            repeat(2) {
                switch.change()
                settle()
                assertTrue(switch.on, "the switch does not show the value of the app")
            }
            assertEquals(listOf(true, false, false), calls)
        }
    }

    @Test
    fun aNewValueStateAndCallbackUpdateTheSameSwitch() {
        var checked by mutableStateOf(false)
        var enabled by mutableStateOf(true)
        var name by mutableStateOf("first")
        val calls = mutableListOf<String>()
        buttonWindow({
            val current = name
            NativeSwitch(checked, { calls += "$current $it" }, enabled = enabled, contentDescription = "$current label")
        }) {
            val first = switch
            assertEquals("first label", first.accessibilityLabel)
            checked = true
            settle()
            assertTrue(first.on)
            assertEquals(emptyList(), calls, "a value from the app was reported")
            name = "second"
            settle()
            first.change()
            settle()
            assertEquals(listOf("second false"), calls)
            assertEquals("second label", first.accessibilityLabel)
            enabled = false
            settle()
            assertEquals(false, first.enabled)
            first.change()
            settle()
            assertEquals(1, calls.size, "a disabled switch reported a change")
            assertTrue(first.on)
            assertEquals(first, switch)
        }
    }

    @Test
    fun aRemovedSwitchReportsNothing() {
        var shown by mutableStateOf(true)
        val calls = mutableListOf<Boolean>()
        buttonWindow({ if (shown) NativeSwitch(false, { calls += it }, contentDescription = "Wi-Fi") }) {
            val kept = switch
            shown = false
            settle()
            assertEquals(emptyList(), root.switches())
            kept.change()
            settle()
            assertEquals(emptyList(), calls)
        }
    }

    /** UIKit's own green is there when the switch has no tint. The tint of the page does not change it. */
    @Test
    fun theOnColourIsTheAccentOfTheAppOrTheGreenOfUIKit() {
        val accents = listOf(null, Color(0xFF7A1FA2), Color(0xFFFF9500), null)
        var accent by mutableStateOf(accents.first())
        buttonWindow({
            CobraTheme(accent = accent) { NativeSwitch(true, {}, contentDescription = "Wi-Fi") }
        }, tint = UIColor.purpleColor) {
            val first = switch
            for (next in accents) {
                accent = next
                settle()
                if (next == null) {
                    assertNull(first.onTintColor)
                } else {
                    assertEquals(next, assertNotNull(first.onTintColor).toComposeColor(root.traitCollection))
                }
            }
            assertEquals(first, switch)
        }
    }

    @Test
    fun withoutACallbackTheSwitchIsDisplayOnly() {
        var checked by mutableStateOf(false)
        buttonWindow({ NativeSwitch(checked, onCheckedChange = null, enabled = false, contentDescription = "Not used") }) {
            assertEquals(false, switch.on)
            checked = true
            settle()
            assertTrue(switch.on)
            assertEquals(false, switch.enabled)
            assertNull(switch.accessibilityLabel)
        }
    }

    @Test
    fun theSameSwitchStaysWhenTheCallbackComesAndGoes() {
        val calls = mutableListOf<Boolean>()
        var callback by mutableStateOf<((Boolean) -> Unit)?>({ calls += it })
        buttonWindow({ NativeSwitch(false, callback, contentDescription = "Wi-Fi") }) {
            val first = switch
            callback = null
            settle()
            assertEquals(first, switch)
            assertNull(switch.accessibilityLabel)
            callback = { calls += it }
            settle()
            assertEquals(first, switch)
            assertEquals("Wi-Fi", switch.accessibilityLabel)
            switch.setOn(true, animated = false)
            switch.sendActionsForControlEvents(UIControlEventValueChanged)
            assertEquals(listOf(true), calls)
        }
    }

    @Test
    fun aParentGetsTheSizeTheSwitchHas() {
        var free = IntSize.Zero
        var asked = IntSize.Zero
        buttonWindow({
            Box {
                NativeSwitch(true, {}, Modifier.onSizeChanged { free = it }, contentDescription = "Free")
                Box(Modifier.width(IntrinsicSize.Min).height(IntrinsicSize.Min).onSizeChanged { asked = it }) {
                    NativeSwitch(true, {}, contentDescription = "Asked")
                }
            }
        }) {
            assertEquals(free, asked)
            val scale = window.screen.scale
            assertEquals((44 * scale).toInt(), free.height)
            val view = root.switches().first()
            // UIKit makes the frame a little wider than the size it lines up with other views.
            view.intrinsicContentSize.useContents {
                assertTrue(abs(free.width - width * scale) <= 1, "${free.width} pixels for $width points")
            }
            view.sizeThatFits(CGSizeMake(0.0, 0.0)).useContents {
                assertTrue(abs(view.widthInPoints - width) < 0.5, "${view.widthInPoints} of $width points")
                assertTrue(abs(view.heightInPoints - height) < 0.5, "${view.heightInPoints} of $height points")
            }
        }
    }
}
