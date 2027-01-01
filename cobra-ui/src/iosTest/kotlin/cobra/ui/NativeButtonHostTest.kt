package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitNotEnabled
import platform.UIKit.UIActivityIndicatorView
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIButtonRole
import platform.UIKit.UIColor
import platform.UIKit.accessibilityLabel
import platform.UIKit.accessibilityTraits
import platform.UIKit.accessibilityValue
import platform.UIKit.isAccessibilityElement
import platform.UIKit.systemRedColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private val Accent = Color(0xFF7A1FA2)
private val OnAccent = Color(0xFFFFF59D)

private fun Color.uiColor() =
    UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())

@OptIn(ExperimentalForeignApi::class)
class NativeButtonHostTest {
    /** Glass exists from iOS 26, so an earlier system can only show the other range. */
    private val ranges = if (isIos26OrLater()) listOf(false, true) else listOf(false)

    private fun expected(glass: Boolean, style: NativeButtonStyle, role: NativeButtonRole): UIButtonConfiguration =
        when (style) {
            NativeButtonStyle.Standard ->
                if (glass) UIButtonConfiguration.glassButtonConfiguration() else UIButtonConfiguration.grayButtonConfiguration()
            NativeButtonStyle.Prominent ->
                if (glass) UIButtonConfiguration.prominentGlassButtonConfiguration() else UIButtonConfiguration.filledButtonConfiguration()
            NativeButtonStyle.Plain -> UIButtonConfiguration.plainButtonConfiguration()
        }.apply {
            title = "Save"
            when {
                style == NativeButtonStyle.Prominent && role == NativeButtonRole.Destructive -> {
                    baseBackgroundColor = UIColor.systemRedColor
                    baseForegroundColor = UIColor.whiteColor
                }
                style == NativeButtonStyle.Prominent -> {
                    baseBackgroundColor = Accent.uiColor()
                    baseForegroundColor = OnAccent.uiColor()
                }
                role == NativeButtonRole.Destructive -> baseForegroundColor = UIColor.systemRedColor
                style == NativeButtonStyle.Plain -> baseForegroundColor = Accent.uiColor()
            }
        }

    @Test
    fun eachStyleAndRoleHasItsConfigurationInBothIosRanges() {
        for (glass in ranges) for (style in NativeButtonStyle.entries) for (role in NativeButtonRole.entries) {
            buttonWindow({
                CompositionLocalProvider(
                    LocalCobraColors provides LocalCobraColors.current.copy(accent = Accent, onAccent = OnAccent),
                ) { IosNativeButton("Save", {}, style = style, role = role, glass = glass) }
            }) {
                val case = "glass=$glass $style $role"
                val button = buttons.single()
                assertEquals(resolved(expected(glass, style, role)), button.configuration, case)
                val nativeRole = if (role == NativeButtonRole.Destructive) UIButtonRole.UIButtonRoleDestructive else UIButtonRole.UIButtonRoleNormal
                assertEquals(nativeRole, button.role, case)
                assertTrue(button.enabled, case)
            }
        }
    }

    /** UIKit blends a filtered title with the colour beneath it, so a white title would not stay white. */
    @Test
    fun theTitleOfAProminentGlassButtonKeepsItsColour() {
        if (!isIos26OrLater()) return
        for (role in NativeButtonRole.entries) {
            var label by mutableStateOf("Save")
            var enabled by mutableStateOf(true)
            buttonWindow({
                IosNativeButton(label, {}, style = NativeButtonStyle.Prominent, role = role, enabled = enabled, glass = true)
            }) {
                val button = buttons.single()
                fun check(step: String) {
                    settle()
                    assertEquals(emptyList(), button.titleFilters(), "$role $step")
                }
                check("mount")
                label = "Save changes"
                check("label")
                button.highlighted = true
                check("pressed")
                button.highlighted = false
                check("released")
                enabled = false
                settle()
                enabled = true
                check("enabled again")
                setTextSize(TestTextSize.Largest)
                check("largest text size")
            }
        }
    }

    private fun UIButton.titleFilters(): List<Any?> =
        generateSequence(titleLabel!!.layer) { it.superlayer.takeIf { above -> above != layer } }
            .flatMap { it.filters.orEmpty() }
            .toList()

    @Test
    fun thePublicButtonUsesGlassFromIos26() = buttonWindow({ NativeButton("Save", {}) }) {
        val shown = buttons.single().configuration
        for (glass in ranges) {
            val configuration = resolved(expected(glass, NativeButtonStyle.Standard, NativeButtonRole.Normal))
            assertEquals(glass == isIos26OrLater(), configuration == shown, "glass=$glass")
        }
    }

    @Test
    fun everyChangeUpdatesTheSameButtonAndATapCallsTheCurrentCallbackOnce() {
        for (glass in ranges) {
            var label by mutableStateOf("Save")
            var style by mutableStateOf(NativeButtonStyle.Standard)
            var role by mutableStateOf(NativeButtonRole.Normal)
            var enabled by mutableStateOf(true)
            var busy by mutableStateOf(false)
            val calls = mutableListOf<String>()
            var callback by mutableStateOf({ calls += "first" })
            buttonWindow({
                IosNativeButton(label, callback, style = style, role = role, enabled = enabled, busy = busy, glass = glass)
            }) {
                val button = buttons.single()
                fun check(step: String, expectedCalls: List<String>) {
                    settle()
                    assertEquals(button, buttons.single(), "$step replaced the button")
                    calls.clear()
                    button.performPrimaryAction()
                    assertEquals(expectedCalls, calls, "$step, glass=$glass")
                }
                check("mount", listOf("first"))
                label = "Save changes"
                check("label", listOf("first"))
                assertEquals("Save changes", button.configuration?.title)
                val standard = button.configuration
                style = NativeButtonStyle.Prominent
                check("style", listOf("first"))
                assertNotEquals(standard, button.configuration)
                role = NativeButtonRole.Destructive
                check("role", listOf("first"))
                assertEquals(UIButtonRole.UIButtonRoleDestructive, button.role)
                assertEquals(UIColor.systemRedColor, button.configuration?.baseBackgroundColor)
                role = NativeButtonRole.Normal
                check("role again", listOf("first"))
                assertEquals(UIButtonRole.UIButtonRoleNormal, button.role)
                callback = { calls += "second" }
                check("callback", listOf("second"))
                enabled = false
                check("disabled", emptyList())
                enabled = true
                check("enabled", listOf("second"))
                busy = true
                check("busy", emptyList())
                assertEquals(1, button.spinners.size)
                busy = false
                check("no longer busy", listOf("second"))
                assertTrue(button.spinners.isEmpty())
                style = NativeButtonStyle.Plain
                check("plain", listOf("second"))
                assertEquals(UIButtonConfiguration.plainButtonConfiguration().background, button.configuration?.background)
                style = NativeButtonStyle.Standard
                check("standard again", listOf("second"))
                assertEquals(standard, button.configuration)
            }
        }
    }

    private fun refusesTaps(enabled: Boolean, busy: Boolean) {
        for (glass in ranges) for (style in NativeButtonStyle.entries) {
            var calls = 0
            buttonWindow({ IosNativeButton("Save", { calls++ }, style = style, enabled = enabled, busy = busy, glass = glass) }) {
                val button = buttons.single()
                button.performPrimaryAction()
                button.sendTap()
                button.actions.forEach(button::sendAction)
                settle()
                assertEquals(0, calls, "glass=$glass $style")
                assertEquals(busy, button.spinners.isNotEmpty(), "a busy button shows as busy, glass=$glass $style")
            }
        }
    }

    @Test fun aDisabledButtonCallsNothing() = refusesTaps(enabled = false, busy = false)

    @Test fun aBusyButtonCallsNothing() = refusesTaps(enabled = true, busy = true)

    @Test fun aDisabledAndBusyButtonCallsNothing() = refusesTaps(enabled = false, busy = true)

    @Test
    fun aBusyButtonKeepsItsColoursWhetherOrNotItIsDisabled() {
        for (glass in ranges) for (style in NativeButtonStyle.entries) {
            var enabled by mutableStateOf(true)
            var busy by mutableStateOf(false)
            buttonWindow({ IosNativeButton("Save", {}, style = style, enabled = enabled, busy = busy, glass = glass) }) {
                fun background() = buttons.single().configuration?.background
                val case = "glass=$glass $style"
                val ready = background()
                busy = true
                settle()
                val whileBusy = buttons.single().configuration
                assertEquals(ready, background(), case)
                assertEquals(UIColor.clearColor, whileBusy?.baseForegroundColor, "$case: the label is hidden")
                enabled = false
                settle()
                assertEquals(whileBusy, buttons.single().configuration, case)
                busy = false
                settle()
                assertNotEquals(whileBusy, buttons.single().configuration, case)
                assertTrue(!buttons.single().enabled, case)
            }
        }
    }

    /** UIKit draws a gray button's title in the tint colour, so the spinner in its place follows the tint too. */
    @Test
    fun theSpinnerOfAGrayButtonFollowsTheTint() {
        buttonWindow({ IosNativeButton("Save", {}, busy = true, glass = false) }, tint = UIColor.purpleColor) {
            val button = buttons.single()
            fun check(step: String) = assertEquals(button.tintColor, button.spinners.single().color, step)
            assertEquals(UIColor.purpleColor, button.tintColor)
            check("busy from the start")
            setTint(UIColor.greenColor)
            assertEquals(UIColor.greenColor, button.tintColor)
            check("a new tint")
            dimTint(true)
            assertNotEquals(UIColor.greenColor, button.tintColor)
            check("dimmed behind an alert")
            dimTint(false)
            assertEquals(UIColor.greenColor, button.tintColor)
            check("after the alert")
        }
    }

    @Test
    fun theSpinnerOfAnyOtherButtonKeepsItsColourWhenTheTintChanges() {
        for (glass in ranges) for (style in NativeButtonStyle.entries) for (role in NativeButtonRole.entries) {
            if (!glass && style == NativeButtonStyle.Standard && role == NativeButtonRole.Normal) continue
            buttonWindow({
                CobraTheme(accent = Accent, applyMaterialTheme = false) {
                    IosNativeButton("Save", {}, style = style, role = role, busy = true, glass = glass)
                }
            }) {
                val before = buttons.single().spinners.single().color
                setTint(UIColor.greenColor)
                assertEquals(before, buttons.single().spinners.single().color, "glass=$glass $style $role")
            }
        }
    }

    /** The guide says what `darkTheme` changes. */
    @Test
    fun aDarkCobraThemeChangesOnlyTheAccentOfAProminentOrPlainButton() {
        for (glass in ranges) for (style in NativeButtonStyle.entries) for (accent in listOf(null, Accent)) {
            var dark by mutableStateOf(false)
            buttonWindow({
                CobraTheme(darkTheme = dark, accent = accent, applyMaterialTheme = false) {
                    IosNativeButton("Save", {}, style = style, glass = glass)
                }
            }) {
                val light = buttons.single().configuration
                dark = true
                settle()
                val changes = style != NativeButtonStyle.Standard && accent == null
                assertEquals(changes, light != buttons.single().configuration, "glass=$glass $style $accent")
            }
        }
    }

    @Test
    fun aProminentButtonWithAnOrangeAccentHasABlackLabel() {
        for (glass in ranges) {
            buttonWindow({
                CobraTheme(accent = Color(0xFFFF9500), applyMaterialTheme = false) {
                    IosNativeButton("Save", {}, style = NativeButtonStyle.Prominent, glass = glass)
                }
            }) {
                assertEquals(Color.Black.uiColor(), button("Save").configuration!!.baseForegroundColor, "glass=$glass")
            }
        }
    }

    @Test
    fun anActionKeptFromAMountedButtonCallsNothingAfterItsRemoval() {
        for (style in NativeButtonStyle.entries) {
            var shown by mutableStateOf(true)
            var calls = 0
            buttonWindow({ if (shown) NativeButton("Save", { calls++ }, style = style) }) {
                val button = buttons.single()
                val kept = button.actions
                assertEquals(1, kept.size)
                button.sendAction(kept.single())
                assertEquals(1, calls, "$style: the kept action is the one a tap runs")
                shown = false
                settle()
                assertTrue(buttons.isEmpty())
                button.sendAction(kept.single())
                button.sendTap()
                assertEquals(1, calls, "$style")
            }
        }
    }

    @Test
    fun busyKeepsTheButtonsSize() {
        for (glass in ranges) for (textSize in TestTextSize.entries) for (label in listOf("OK", "Save changes")) {
            var busy by mutableStateOf(false)
            buttonWindow({
                Column {
                    IosNativeButton(label, {}, busy = busy, glass = glass)
                    IosNativeButton(label, {}, Modifier.width(160.dp), busy = busy, glass = glass)
                }
            }, textSize) {
                fun sizes() = buttons.map { it.widthInPoints to it.heightInPoints }
                val before = sizes()
                busy = true
                settle()
                val case = "$label at $textSize, glass=$glass"
                assertTrue(buttons.all { it.spinners.isNotEmpty() }, case)
                assertEquals(before, sizes(), case)
                val other = TestTextSize.entries.single { it != textSize }
                setTextSize(other)
                val changed = sizes()
                assertNotEquals(before, changed, "$case: a busy button follows the text size")
                busy = false
                settle()
                assertEquals(changed, sizes(), case)
                busy = true
                setTextSize(textSize)
                busy = false
                settle()
                assertEquals(before, sizes(), case)
            }
        }
    }

    @Test
    fun voiceOverGetsOneButtonWithItsLabelStateAndBusyLabel() {
        var enabled by mutableStateOf(true)
        var busy by mutableStateOf(false)
        var busyLabel by mutableStateOf<String?>("Saving")
        buttonWindow({ NativeButton("Save", {}, enabled = enabled, busy = busy, busyLabel = busyLabel) }) {
            val button = buttons.single()
            fun check(state: String?, refusing: Boolean) {
                settle()
                assertTrue(button.isAccessibilityElement)
                assertEquals("Save", button.accessibilityLabel)
                assertEquals(state, button.accessibilityValue)
                assertEquals(UIAccessibilityTraitButton, button.accessibilityTraits and UIAccessibilityTraitButton)
                assertEquals(refusing, button.accessibilityTraits and UIAccessibilityTraitNotEnabled != 0uL)
            }
            check(state = null, refusing = false)
            enabled = false
            check(state = null, refusing = true)
            busy = true
            check(state = "Saving", refusing = true)
            enabled = true
            check(state = "Saving", refusing = true)
            busyLabel = "Still saving"
            check(state = "Still saving", refusing = true)
            busyLabel = null
            check(state = null, refusing = true)
            busyLabel = "Saving"
            busy = false
            check(state = null, refusing = false)
        }
    }

    private val UIButton.spinners: List<UIActivityIndicatorView>
        get() = subviews.mapNotNull { it as? UIActivityIndicatorView }.filter { it.animating && !it.hidden }
}
