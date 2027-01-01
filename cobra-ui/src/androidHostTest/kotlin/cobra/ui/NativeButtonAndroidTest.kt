package cobra.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val Page = Color(0xFFE0D0F0)
private val Container = Color(0xFF102030)
private val Content = Color(0xFFF1E2D3)
private val TonalContainer = Color(0xFF203040)
private val TonalContent = Color(0xFFE2D3C4)
private val Error = Color(0xFF304050)
private val OnError = Color(0xFFD3C4B5)
private val ErrorContainer = Color(0xFF405060)
private val OnErrorContainer = Color(0xFFC4B5A6)

private val AppColours = lightColorScheme(
    primary = Container,
    onPrimary = Content,
    secondaryContainer = TonalContainer,
    onSecondaryContainer = TonalContent,
    error = Error,
    onError = OnError,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,
)

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeButtonAndroidTest {
    private fun SemanticsNodeInteraction.colours(): Set<Color> {
        val pixels = captureToImage().toPixelMap()
        return buildSet { for (x in 0 until pixels.width) for (y in 0 until pixels.height) add(pixels[x, y]) }
    }

    private fun coloursOf(style: NativeButtonStyle, role: NativeButtonRole, busy: Boolean = false, enabled: Boolean = true): Set<Color> {
        var seen = emptySet<Color>()
        runComposeUiTest {
            mainClock.autoAdvance = !busy
            setContent {
                Coloured { NativeButton("HHHH", {}, Modifier.testTag("button"), style, role, enabled, busy) }
            }
            if (busy) mainClock.advanceTimeBy(700)
            seen = onNodeWithTag("button").colours()
        }
        return seen
    }

    private val expected = mapOf(
        (NativeButtonStyle.Prominent to NativeButtonRole.Normal) to (Container to Content),
        (NativeButtonStyle.Prominent to NativeButtonRole.Destructive) to (Error to OnError),
        (NativeButtonStyle.Standard to NativeButtonRole.Normal) to (TonalContainer to TonalContent),
        (NativeButtonStyle.Standard to NativeButtonRole.Destructive) to (ErrorContainer to OnErrorContainer),
        (NativeButtonStyle.Plain to NativeButtonRole.Normal) to (Page to Container),
        (NativeButtonStyle.Plain to NativeButtonRole.Destructive) to (Page to Error),
    )

    @Test
    fun eachStyleAndRoleTakesItsColoursFromTheAppsMaterialTheme() {
        for ((case, pair) in expected) {
            val seen = coloursOf(case.first, case.second)
            assertTrue(pair.first in seen, "$case has no container ${pair.first}")
            assertTrue(pair.second in seen, "$case has no content ${pair.second}")
        }
    }

    @Test
    fun aReadyOrDisabledButtonIsDrawnAsMaterialsOwn() {
        for (enabled in listOf(true, false)) runComposeUiTest {
            setContent {
                Coloured {
                    Column {
                        val material = Modifier.heightIn(min = 48.dp)
                        FilledTonalButton({}, material.testTag("material-Standard"), enabled) { Text("HHHH", textAlign = TextAlign.Center) }
                        NativeButton("HHHH", {}, Modifier.testTag("Standard"), NativeButtonStyle.Standard, enabled = enabled)
                        Button({}, material.testTag("material-Prominent"), enabled) { Text("HHHH", textAlign = TextAlign.Center) }
                        NativeButton("HHHH", {}, Modifier.testTag("Prominent"), NativeButtonStyle.Prominent, enabled = enabled)
                        TextButton({}, material.testTag("material-Plain"), enabled) { Text("HHHH", textAlign = TextAlign.Center) }
                        NativeButton("HHHH", {}, Modifier.testTag("Plain"), NativeButtonStyle.Plain, enabled = enabled)
                    }
                }
            }
            for (style in NativeButtonStyle.entries) {
                val material = onNodeWithTag("material-$style").captureToImage().toPixelMap().buffer
                assertContentEquals(material, onNodeWithTag("$style").captureToImage().toPixelMap().buffer, "$style, $enabled")
            }
        }
    }

    @Test
    fun aDisabledButtonLooksDisabledAndABusyOneKeepsItsColoursEvenWhenDisabled() {
        for ((case, pair) in expected) {
            // A plain button has no container, so only its label can change.
            val own = if (case.first == NativeButtonStyle.Plain) pair.second else pair.first
            assertFalse(own in coloursOf(case.first, case.second, enabled = false), "$case, disabled")
            for (enabled in listOf(true, false)) {
                val busy = coloursOf(case.first, case.second, busy = true, enabled = enabled)
                assertTrue(pair.first in busy, "$case busy, enabled=$enabled: container")
                assertTrue(pair.second in busy, "$case busy, enabled=$enabled: progress indicator")
            }
        }
    }

    @Test
    fun aBusyButtonShowsAProgressIndicatorInPlaceOfItsLabel() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            Coloured {
                NativeButton("HHHHHHHHHHHHHHHH", {}, Modifier.width(300.dp).testTag("button"), busy = true)
            }
        }
        mainClock.advanceTimeBy(700)
        val pixels = onNodeWithTag("button").captureToImage().toPixelMap()
        // The left quarter is clear of the centred indicator, where the label is when the button is not busy.
        for (x in pixels.width / 8 until pixels.width * 3 / 8) for (y in pixels.height / 4 until pixels.height * 3 / 4) {
            assertEquals(TonalContainer, pixels[x, y], "$x,$y")
        }
        assertTrue(TonalContent in onNodeWithTag("button").colours())
    }

    @Test
    fun everyChangeIsShownAndATapCallsTheCurrentCallbackOnce() = runComposeUiTest {
        var label by mutableStateOf("Save")
        var style by mutableStateOf(NativeButtonStyle.Standard)
        var role by mutableStateOf(NativeButtonRole.Normal)
        var enabled by mutableStateOf(true)
        var busy by mutableStateOf(false)
        val calls = mutableListOf<String>()
        var callback by mutableStateOf({ calls += "first" })
        setContent {
            Coloured {
                NativeButton(label, callback, Modifier.testTag("button"), style, role, enabled, busy, "Saving")
            }
        }
        val button = onNodeWithTag("button")
        val id = button.fetchSemanticsNode().id
        fun check(step: String, expectedCalls: List<String>, container: Color? = null) {
            waitForIdle()
            assertEquals(id, button.fetchSemanticsNode().id, step)
            if (container != null) assertTrue(container in button.colours(), step)
            calls.clear()
            button.performClick()
            waitForIdle()
            assertEquals(expectedCalls, calls, step)
        }
        check("mount", listOf("first"), TonalContainer)
        label = "Save changes"
        check("label", listOf("first"))
        onNodeWithText("Save changes").assertExists()
        style = NativeButtonStyle.Prominent
        check("style", listOf("first"), Container)
        role = NativeButtonRole.Destructive
        check("role", listOf("first"), Error)
        callback = { calls += "second" }
        check("callback", listOf("second"))
        enabled = false
        check("disabled", emptyList())
        button.assertIsNotEnabled()
        enabled = true
        check("enabled", listOf("second"))
        button.assertIsEnabled()
        busy = true
        check("busy", emptyList(), Error)
        busy = false
        check("no longer busy", listOf("second"), Error)
        style = NativeButtonStyle.Plain
        check("plain", listOf("second"))
        style = NativeButtonStyle.Standard
        check("standard", listOf("second"), ErrorContainer)
    }

    private fun refusesTaps(enabled: Boolean, busy: Boolean) = forEachStyle { style ->
        var calls = 0
        setContent {
            MaterialTheme { NativeButton("Save", { calls++ }, Modifier.testTag("button"), style, enabled = enabled, busy = busy) }
        }
        onNodeWithTag("button").performClick()
        onNodeWithTag("button").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
        waitForIdle()
        assertEquals(0, calls)
        onNodeWithTag("button").assertIsNotEnabled()
    }

    @Test fun aDisabledButtonCallsNothing() = refusesTaps(enabled = false, busy = false)

    @Test fun aBusyButtonCallsNothing() = refusesTaps(enabled = true, busy = true)

    @Test fun aDisabledAndBusyButtonCallsNothing() = refusesTaps(enabled = false, busy = true)

    @Test
    fun anActionKeptFromAMountedButtonCallsNothingAfterItsRemoval() = forEachStyle { style ->
        var shown by mutableStateOf(true)
        var calls = 0
        setContent { MaterialTheme { if (shown) NativeButton("Save", { calls++ }, Modifier.testTag("button"), style) } }
        val kept = onNodeWithTag("button").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        runOnIdle { kept() }
        assertEquals(1, calls, "the kept action is the one a tap runs")
        shown = false
        waitForIdle()
        onNodeWithTag("button").assertDoesNotExist()
        runOnIdle { kept() }
        assertEquals(1, calls)
    }

    private fun keptActionCallsNothingAfterRemoval(enabled: Boolean, busy: Boolean) = forEachStyle { style ->
        var shown by mutableStateOf(true)
        var calls = 0
        setContent {
            MaterialTheme {
                if (shown) NativeButton("Save", { calls++ }, Modifier.testTag("button"), style, enabled = enabled, busy = busy)
            }
        }
        val kept = onNodeWithTag("button").fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        runOnIdle { kept() }
        shown = false
        waitForIdle()
        onNodeWithTag("button").assertDoesNotExist()
        runOnIdle { kept() }
        assertEquals(0, calls)
    }

    @Test fun anActionKeptFromADisabledButtonCallsNothing() = keptActionCallsNothingAfterRemoval(enabled = false, busy = false)

    @Test fun anActionKeptFromABusyButtonCallsNothing() = keptActionCallsNothingAfterRemoval(enabled = true, busy = true)

    private fun forEachStyle(test: ComposeUiTest.(NativeButtonStyle) -> Unit) {
        for (style in NativeButtonStyle.entries) runComposeUiTest { test(style) }
    }

    /** Touches on the screen, which a semantic click does not make. */
    @Test
    fun aTouchAnywhereOnAPlainButtonCallsOnceAndADragFromItOnlyScrolls() = runComposeUiTest {
        var calls = 0
        val scroll = ScrollState(0)
        setContent {
            MaterialTheme {
                Column(Modifier.height(600.dp).verticalScroll(scroll)) {
                    Spacer(Modifier.height(400.dp))
                    NativeButton("Save", { calls++ }, Modifier.testTag("button"), NativeButtonStyle.Plain)
                    Spacer(Modifier.height(800.dp))
                }
            }
        }
        val button = onNodeWithTag("button")
        button.performTouchInput { click(center) }
        waitForIdle()
        assertEquals(1, calls, "in the middle")
        // As near as its round end lets it: Material takes no touch outside that.
        button.performTouchInput { click(Offset(8.dp.toPx(), 8.dp.toPx())) }
        waitForIdle()
        assertEquals(2, calls, "near a corner")
        button.performTouchInput { swipe(center, center - Offset(0f, 200.dp.toPx())) }
        waitForIdle()
        assertTrue(scroll.value > 0, "the page did not scroll")
        assertEquals(2, calls, "after the drag")
        button.performTouchInput { click(center) }
        waitForIdle()
        assertEquals(3, calls, "after the page has moved")
    }

    /** Material takes no touch outside the round ends of a button. */
    @Test
    fun aButtonTakesATouchNearItsCornerWhereMaterialsOwnDoes() = runComposeUiTest {
        var calls = 0
        setContent {
            MaterialTheme {
                Column(Modifier.padding(top = 200.dp)) {
                    TextButton({ calls++ }, Modifier.heightIn(min = 48.dp).testTag("material")) { Text("Save") }
                    for (style in NativeButtonStyle.entries) NativeButton("Save", { calls++ }, Modifier.testTag("$style"), style)
                }
            }
        }
        for (tag in listOf("material") + NativeButtonStyle.entries.map { "$it" }) {
            val callsAtEachDp = (1..12).map { distance ->
                calls = 0
                onNodeWithTag(tag).performTouchInput { click(Offset(distance.dp.toPx(), distance.dp.toPx())) }
                waitForIdle()
                calls
            }
            assertEquals(List(7) { 0 } + List(5) { 1 }, callsAtEachDp, tag)
        }
    }

    @Test
    fun everyButtonIsAtLeast48High() = forEachStyle { style ->
        setContent { MaterialTheme { NativeButton("Save", {}, Modifier.testTag("button"), style) } }
        onNodeWithTag("button").assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun busyKeepsTheButtonsSize() {
        for (fontScale in listOf(1f, 2f)) for (label in listOf("I", "Save changes")) runComposeUiTest {
            var busy by mutableStateOf(false)
            setContent {
                Themed(fontScale) {
                    Column {
                        NativeButton(label, {}, Modifier.testTag("free"), busy = busy)
                        NativeButton(label, {}, Modifier.width(160.dp).testTag("fixed"), busy = busy)
                    }
                }
            }
            fun bounds() = listOf("free", "fixed").map { onNodeWithTag(it).fetchSemanticsNode().size }
            val before = bounds()
            busy = true
            waitForIdle()
            assertEquals(before, bounds(), "$label at $fontScale")
            busy = false
            waitForIdle()
            assertEquals(before, bounds(), "$label at $fontScale")
        }
    }

    @Test
    fun talkBackGetsOneButtonWithItsLabelStateAndBusyLabel() = runComposeUiTest {
        var enabled by mutableStateOf(true)
        var busy by mutableStateOf(false)
        var busyLabel by mutableStateOf<String?>("Saving")
        setContent {
            MaterialTheme { NativeButton("Save", {}, Modifier.testTag("button"), enabled = enabled, busy = busy, busyLabel = busyLabel) }
        }
        fun check(state: String?, refusing: Boolean) {
            waitForIdle()
            onAllNodesWithText("Save").assertCountEquals(1)
            onAllNodes(hasClickAction()).assertCountEquals(1)
            val config = onNodeWithTag("button").fetchSemanticsNode().config
            assertEquals(listOf("Save"), config[SemanticsProperties.Text].map { it.text })
            assertEquals(Role.Button, config[SemanticsProperties.Role])
            assertEquals(state, config.getOrNull(SemanticsProperties.StateDescription))
            assertEquals(refusing, SemanticsProperties.Disabled in config)
            assertEquals<ProgressBarRangeInfo?>(null, config.getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        }
        check(state = null, refusing = false)
        enabled = false
        check(state = null, refusing = true)
        busy = true
        check(state = "Saving", refusing = true)
        enabled = true
        check(state = "Saving", refusing = true)
        busyLabel = null
        check(state = null, refusing = true)
        busyLabel = "Saving"
        busy = false
        check(state = null, refusing = false)
    }

    private val labels = listOf("Save", "Save changes")
    private val fontScales = listOf(1f, 2f)

    @Test
    fun aRowOfMinimumHeightGivesBothButtonsTheHeightOfTheTaller() {
        for (fontScale in fontScales) for (label in labels) runComposeUiTest {
            setContent {
                Themed(fontScale) {
                    Row(Modifier.width(320.dp).height(IntrinsicSize.Min)) {
                        NativeButton("OK", {}, Modifier.width(160.dp).fillMaxHeight().testTag("short"))
                        NativeButton(label, {}, Modifier.width(160.dp).fillMaxHeight().testTag("long"))
                    }
                }
            }
            val case = "$label at $fontScale"
            val short = onNodeWithTag("short").fetchSemanticsNode().size
            assertEquals(short, onNodeWithTag("long").fetchSemanticsNode().size, case)
            assertTrue(short.height >= with(density) { 48.dp.roundToPx() }, "$case: $short")
            assertLabelFits(label, case)
        }
    }

    @Test
    fun aColumnOfMaximumWidthIsAsWideAsItsWidestButton() {
        for (fontScale in fontScales) for (label in labels) runComposeUiTest {
            setContent {
                Themed(fontScale) {
                    Column {
                        NativeButton(label, {}, Modifier.testTag("natural"))
                        Column(Modifier.width(IntrinsicSize.Max).testTag("column")) {
                            NativeButton("OK", {}, Modifier.fillMaxWidth())
                            NativeButton(label, {}, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            assertEquals(
                onNodeWithTag("natural").fetchSemanticsNode().size.width,
                onNodeWithTag("column").fetchSemanticsNode().size.width,
                "$label at $fontScale",
            )
        }
    }

    @Test
    fun theReportedHeightForAWidthIsTheHeightAtThatWidth() {
        for (fontScale in fontScales) for (label in labels) for (width in listOf(100, 160, 300)) runComposeUiTest {
            val asked = Asked()
            setContent { Themed(fontScale) { Asking(asked, width) { NativeButton(label, {}, Modifier.testTag("button")) } } }
            asked.assertMatches(onNodeWithTag("button").fetchSemanticsNode().size.height, "$label at $fontScale, $width wide")
            assertLabelFits(label, "$label at $fontScale, $width wide")
        }
    }

    @Test
    fun aChangedLabelOrTextSizeIsReportedAndUsed() = runComposeUiTest {
        var label by mutableStateOf("Save")
        var fontScale by mutableStateOf(1f)
        val asked = Asked()
        setContent { Themed(fontScale) { Asking(asked, 160) { NativeButton(label, {}, Modifier.testTag("button")) } } }
        fun check(case: String): Asked {
            waitForIdle()
            asked.assertMatches(onNodeWithTag("button").fetchSemanticsNode().size.height, case)
            assertLabelFits(label, case)
            return asked.copy()
        }
        val save = check("Save")
        label = "Save changes"
        val saveChanges = check("Save changes")
        assertTrue(saveChanges.maxWidth > save.maxWidth)
        fontScale = 2f
        val larger = check("Save changes, larger")
        assertTrue(larger.maxWidth > saveChanges.maxWidth)
        assertTrue(larger.minHeight > saveChanges.minHeight)
        label = "Save"
        assertTrue(check("Save, larger").minHeight < larger.minHeight)
        fontScale = 1f
        assertEquals(save, check("Save again"))
    }

    /** Long words of equal width, one to a line, reach further into the corners than any other label. */
    @Test
    fun everyLineOfALongLabelIsClearOfTheRoundCorners() {
        for (style in NativeButtonStyle.entries) for ((fontScale, letters) in listOf(1f to 23, 2f to 12)) for (lines in 2..8) runComposeUiTest {
            // A plain button has less padding, so its lines are longer.
            val longer = if (style != NativeButtonStyle.Plain) 0 else if (fontScale == 1f) 2 else 1
            val label = List(lines) { "H".repeat(letters + longer) }.joinToString(" ")
            setContent {
                Coloured {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        NativeButton(label, {}, Modifier.width(300.dp).testTag("button"), style)
                    }
                }
            }
            val case = "$style, $lines lines at $fontScale"
            val layout = textLayout(label)
            assertEquals(lines, layout.lineCount, case)
            assertTrue(layout.getLineRight(0) - layout.getLineLeft(0) > layout.size.width * 0.85f, "$case: a short line")
            val button = onNodeWithTag("button").fetchSemanticsNode().boundsInRoot
            val text = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val pixels = onNodeWithTag("button").captureToImage().toPixelMap()
            val container = expected.getValue(style to NativeButtonRole.Normal).first
            val capital = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() } * 0.72f
            for (line in 0 until lines) {
                val baseline = layout.getLineBaseline(line)
                for (x in listOf(layout.getLineLeft(line) - 2, layout.getLineRight(line) + 2)) for (y in listOf(baseline - capital, baseline)) {
                    val at = pixels[(text.left - button.left + x).toInt(), (text.top - button.top + y).toInt()]
                    assertEquals(container, at, "$case: beside line $line at $x, $y")
                }
            }
        }
    }

    private fun ComposeUiTest.textLayout(label: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun ComposeUiTest.assertLabelFits(label: String, case: String) {
        val layout = textLayout(label)
        // Not hasVisualOverflow: a centred line is laid out in all the width on offer, which reads as an overflow.
        assertFalse(layout.didOverflowHeight, case)
        assertEquals(label.length, layout.getLineEnd(layout.lineCount - 1), case)
        for (line in 0 until layout.lineCount) {
            assertTrue(layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1, "$case: line $line")
        }
        val text = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val button = onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        assertTrue(text.top >= button.top && text.bottom <= button.bottom, "$case: $text in $button")
        assertTrue(text.left >= button.left && text.right <= button.right, "$case: $text in $button")
    }
}

/** The top padding keeps a capture clear of the title bar that the test's activity draws over its content. */
@Composable
private fun Coloured(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AppColours) { Box(Modifier.padding(top = 200.dp).background(Page)) { content() } }
}

@Composable
internal fun Themed(fontScale: Float, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
        MaterialTheme(content = content)
    }
}

internal data class Asked(var minHeight: Int = 0, var maxHeight: Int = 0, var maxWidth: Int = 0, var laidOut: IntSize = IntSize.Zero) {
    fun assertMatches(buttonHeight: Int, case: String) {
        assertEquals(laidOut.height.toDouble(), minHeight.toDouble(), 2.0, "$case: $this")
        assertEquals(laidOut.height.toDouble(), maxHeight.toDouble(), 2.0, "$case: $this")
        assertEquals(laidOut.height, buttonHeight, "$case: $this")
    }
}

/** Ask for the child's sizes, then lay it out at [widthInDp]. */
@Composable
internal fun Asking(asked: Asked, widthInDp: Int, content: @Composable () -> Unit) {
    Layout(content) { measurables, _ ->
        val child = measurables.single()
        val width = widthInDp.dp.roundToPx()
        asked.minHeight = child.minIntrinsicHeight(width)
        asked.maxHeight = child.maxIntrinsicHeight(width)
        asked.maxWidth = child.maxIntrinsicWidth(Constraints.Infinity)
        val placeable = child.measure(Constraints(minWidth = width, maxWidth = width))
        asked.laidOut = IntSize(placeable.width, placeable.height)
        layout(width, placeable.height) { placeable.place(0, 0) }
    }
}
