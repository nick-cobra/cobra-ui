package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TestIcon = NativeIcon(
    symbol = "bell",
    image = ImageVector.Builder(
        name = "BellTest",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(fill = SolidColor(Color.Black)) {
        moveTo(4f, 4f)
        lineTo(20f, 4f)
        lineTo(20f, 20f)
        lineTo(4f, 20f)
        close()
    }.build(),
)

private val TestScheme = lightColorScheme(
    primary = Color(0xFF0B57D0),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF1A1C1E),
    onSurfaceVariant = Color(0xFF44474E),
    secondaryContainer = Color(0xFFD3E3FD),
    onSecondaryContainer = Color(0xFF041E49),
    error = Color(0xFFBA1A1A),
    outlineVariant = Color(0xFF9900CC),
)

private class RecordingLayoutObserver : ListItemLayoutObserver {
    val layouts = mutableMapOf<Pair<ListItemTextSlot, String>, TextLayoutResult>()
    val textBounds = mutableMapOf<Pair<ListItemTextSlot, String>, Rect>()
    val rowBounds = mutableMapOf<String, Rect>()
    var sectionBounds: Rect? = null

    private fun LayoutCoordinates.rect(): Rect = Rect(positionInRoot(), size.toSize())

    override fun onTextLayout(slot: ListItemTextSlot, text: String, result: TextLayoutResult) {
        layouts[slot to text] = result
    }

    override fun onTextCoordinates(slot: ListItemTextSlot, text: String, coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) textBounds[slot to text] = coordinates.rect()
    }

    override fun onRowCoordinates(title: String, coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) rowBounds[title] = coordinates.rect()
    }

    override fun onSectionCoordinates(coordinates: LayoutCoordinates) {
        if (coordinates.isAttached) sectionBounds = coordinates.rect()
    }
}

private fun PixelMap.countNear(target: Color, tolerance: Float = 0.04f): Int =
    (0 until width).sumOf { x ->
        (0 until height).count { y ->
            val c = this[x, y]
            abs(c.red - target.red) <= tolerance &&
                abs(c.green - target.green) <= tolerance &&
                abs(c.blue - target.blue) <= tolerance
        }
    }

private fun PixelMap.diffPixels(other: PixelMap): Int {
    val w = minOf(width, other.width)
    val h = minOf(height, other.height)
    return (0 until w).sumOf { x ->
        (0 until h).count { y -> this[x, y] != other[x, y] }
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CobraSectionAndroidTest {
    @Test
    fun ac1EveryTrailingPartSubtitleIconHeaderFooterAndNoSeparators() = runComposeUiTest {
        setContent {
            MaterialTheme(TestScheme) {
                CobraThemeFromMaterial {
                    Column(Modifier.padding(top = 64.dp).verticalScroll(rememberScrollState())) {
                        CobraSection(
                            modifier = Modifier.testTag("section"),
                            header = "Account",
                            footer = "Applies to this device.",
                        ) {
                            CobraListItem("Plain", Modifier.testTag("plain"), onClick = {})
                            CobraListItem("Disclosure", Modifier.testTag("disclosure"), trailing = CobraListItemTrailing.Disclosure, onClick = {})
                            CobraListItem("PlainRef", Modifier.testTag("plain-ref"), onClick = {})
                            CobraListItem("Checked", Modifier.testTag("checked"), trailing = CobraListItemTrailing.Checkmark, onClick = {})
                            CobraListItem("Language", Modifier.testTag("value"), subtitle = "Used for menus", icon = TestIcon, trailing = CobraListItemTrailing.Value("English", disclosure = true), onClick = {})
                            CobraListItem("Alerts", Modifier.testTag("switch"), trailing = CobraListItemTrailing.Switch(true) {})
                        }
                    }
                }
            }
        }
        onNodeWithText("Account").assertIsDisplayed()
        onNodeWithText("Applies to this device.").assertIsDisplayed()
        for (tag in listOf("plain", "disclosure", "checked", "value", "switch")) {
            val bounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.width > 0f && bounds.height > 0f, "$tag bounds=$bounds")
        }
        // Android shows nothing for Disclosure: the trailing third matches a None row.
        val disclosurePixels = onNodeWithTag("disclosure").captureToImage().toPixelMap()
        val refPixels = onNodeWithTag("plain-ref").captureToImage().toPixelMap()
        val trailingStart = disclosurePixels.width * 2 / 3
        val trailingDiffs = (trailingStart until disclosurePixels.width).sumOf { x ->
            (0 until minOf(disclosurePixels.height, refPixels.height)).count { y ->
                disclosurePixels[x, y] != refPixels[x, y]
            }
        }
        assertEquals(0, trailingDiffs, "Android Disclosure should draw no trailing indicator")

        // Checkmark draws in primary colour in the trailing area.
        val checkedPixels = onNodeWithTag("checked").captureToImage().toPixelMap()
        assertTrue(checkedPixels.countNear(TestScheme.primary) > 20, "Checkmark should draw in primary colour")

        // Value row draws its icon and value, and section draws no outlineVariant separators.
        val valuePixels = onNodeWithTag("value").captureToImage().toPixelMap()
        assertTrue(valuePixels.countNear(TestScheme.onSurfaceVariant) > 100, "Icon and subtitle/value should draw")
        val sectionPixels = onNodeWithTag("section").captureToImage().toPixelMap()
        assertEquals(0, sectionPixels.countNear(TestScheme.outlineVariant), "Android section must draw no separators")
    }

    @Test
    fun ac2ClicksCallbackReplacementSwitchRowDisabledAndRefusedCombination() {
        runComposeUiTest {
            val clickLog = mutableListOf<String>()
            val switchLog = mutableListOf<String>()
            var clickVersion by mutableStateOf("first")
            var switchVersion by mutableStateOf("first")
            var checked by mutableStateOf(false)
            var enabled by mutableStateOf(true)
            setContent {
                MaterialTheme(TestScheme) {
                    val currentClick = clickVersion
                    val currentSwitch = switchVersion
                    CobraSection {
                        CobraListItem(
                            title = "Profile",
                            modifier = Modifier.testTag("click-row"),
                            enabled = enabled,
                            onClick = { clickLog += currentClick },
                        )
                        CobraListItem(
                            title = "Static",
                            modifier = Modifier.testTag("static-row"),
                        )
                        CobraListItem(
                            title = "Notifications",
                            modifier = Modifier.testTag("switch-row"),
                            trailing = CobraListItemTrailing.Switch(checked) {
                                switchLog += "$currentSwitch:$it"
                                checked = it
                            },
                            enabled = enabled,
                        )
                    }
                }
            }

            // Static row has no click action and does not react.
            assertNull(onNodeWithTag("static-row").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))

            // Clickable row runs first callback once, then replaced callback once.
            onNodeWithTag("click-row").performTouchInput { click() }
            assertEquals(listOf("first"), clickLog)
            clickVersion = "second"
            waitForIdle()
            onNodeWithTag("click-row").performTouchInput { click() }
            assertEquals(listOf("first", "second"), clickLog)

            // Switch row: tap title side (left), then tap switch side (right).
            onNodeWithTag("switch-row").assertIsOff().performTouchInput {
                click(Offset(width * 0.2f, centerY))
            }
            onNodeWithTag("switch-row").assertIsOn()
            assertEquals(listOf("first:true"), switchLog)

            switchVersion = "second"
            waitForIdle()
            onNodeWithTag("switch-row").performTouchInput {
                click(Offset(width - 48f, centerY))
            }
            onNodeWithTag("switch-row").assertIsOff()
            assertEquals(listOf("first:true", "second:false"), switchLog)

            // Disabled rows run nothing on taps to text or switch.
            enabled = false
            waitForIdle()
            onNodeWithTag("click-row").assertIsNotEnabled().performTouchInput { click() }
            onNodeWithTag("switch-row").assertIsNotEnabled().performTouchInput {
                click(Offset(width * 0.2f, centerY))
                click(Offset(width - 48f, centerY))
            }
            assertEquals(2, clickLog.size)
            assertEquals(2, switchLog.size)
        }

        // onClick together with Switch is refused with IllegalArgumentException.
        assertFailsWith<IllegalArgumentException> {
            runComposeUiTest {
                setContent {
                    CobraListItem(
                        title = "Invalid",
                        trailing = CobraListItemTrailing.Switch(false) {},
                        onClick = {},
                    )
                }
            }
        }
    }

    @Test
    fun ac3PressedSelectedDisabledAndDestructiveLookDifferentWithPlatformColours() = runComposeUiTest {
        setContent {
            MaterialTheme(TestScheme) {
                CobraThemeFromMaterial {
                    Column(Modifier.padding(top = 64.dp)) {
                        CobraSection {
                            CobraListItem("Normal", Modifier.testTag("normal"), icon = TestIcon, onClick = {})
                            CobraListItem("Selected", Modifier.testTag("selected"), icon = TestIcon, selected = true, onClick = {})
                            CobraListItem("Disabled", Modifier.testTag("disabled"), icon = TestIcon, enabled = false, onClick = {})
                            CobraListItem("Delete", Modifier.testTag("destructive"), icon = TestIcon, role = NativeButtonRole.Destructive, onClick = {})
                        }
                    }
                }
            }
        }

        val normalBefore = onNodeWithTag("normal").captureToImage().toPixelMap()
        val selectedPixels = onNodeWithTag("selected").captureToImage().toPixelMap()
        val disabledPixels = onNodeWithTag("disabled").captureToImage().toPixelMap()
        val destructivePixels = onNodeWithTag("destructive").captureToImage().toPixelMap()

        // Selected uses secondaryContainer colour.
        assertTrue(selectedPixels.countNear(TestScheme.secondaryContainer) > 1000, "Selected should use secondaryContainer")
        assertEquals(0, normalBefore.countNear(TestScheme.secondaryContainer))

        // Destructive uses error colour.
        assertTrue(destructivePixels.countNear(TestScheme.error) > 50, "Destructive should use error colour")
        assertEquals(0, normalBefore.countNear(TestScheme.error))

        // Disabled differs from normal (muted icon/text, fewer full-opacity onSurfaceVariant pixels).
        assertTrue(disabledPixels.diffPixels(normalBefore) > 500, "Disabled must look different from normal")
        assertTrue(
            disabledPixels.countNear(TestScheme.onSurfaceVariant) < normalBefore.countNear(TestScheme.onSurfaceVariant) / 2,
            "Disabled should fade foreground colour",
        )

        // Pressed state applies the single Material 3 state layer (10% onSurface over surface).
        val expectedPressed = TestScheme.onSurface.copy(alpha = 0.10f).compositeOver(TestScheme.surface)
        onNodeWithTag("normal").performTouchInput { down(center) }
        waitForIdle()
        val pressedPixels = onNodeWithTag("normal").captureToImage().toPixelMap()
        onNodeWithTag("normal").performTouchInput { up() }
        fun PixelMap.countNearRightHalf(target: Color): Int =
            (width / 2 until width).sumOf { x ->
                (0 until height).count { y ->
                    val c = this[x, y]
                    abs(c.red - target.red) <= 0.05f &&
                        abs(c.green - target.green) <= 0.05f &&
                        abs(c.blue - target.blue) <= 0.05f
                }
            }
        assertTrue(pressedPixels.countNearRightHalf(expectedPressed) > 1000, "Pressed must use Material 3 pressed state-layer colour")
        assertEquals(0, normalBefore.countNearRightHalf(expectedPressed))
    }

    @Test
    fun ac5NoOverflowOrEllipsisIn320DpWindowAtDefaultAnd2xFontScale() {
        val originalFontScale = RuntimeEnvironment.getFontScale()
        try {
            for (scale in listOf(1.0f, 2.0f)) {
                RuntimeEnvironment.setFontScale(scale)
                val observer = RecordingLayoutObserver()
                var observedFontScale = 0f
                runComposeUiTest {
                    setContent {
                        observedFontScale = LocalDensity.current.fontScale
                        CompositionLocalProvider(LocalListItemLayoutObserver provides observer) {
                            MaterialTheme(TestScheme) {
                                CobraThemeFromMaterial {
                                    Box(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                                        CobraSection(
                                            header = "Account and notifications",
                                            footer = "Changes apply to all your devices the next time they connect.",
                                        ) {
                                            CobraListItem(
                                                title = "Language",
                                                trailing = CobraListItemTrailing.Value("English", disclosure = true),
                                                onClick = {},
                                            )
                                            CobraListItem(
                                                title = "Preferred region",
                                                trailing = CobraListItemTrailing.Value("Australia", disclosure = true),
                                                onClick = {},
                                            )
                                            CobraListItem(
                                                title = "Notifications for team changes",
                                                subtitle = "Sent to every coach of the team",
                                                trailing = CobraListItemTrailing.Value("Only on weekdays", disclosure = true),
                                                onClick = {},
                                            )
                                            CobraListItem(
                                                title = "Remind me before each session",
                                                subtitle = "One hour before it starts",
                                                trailing = CobraListItemTrailing.Switch(true) {},
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    waitForIdle()
                }
                assertEquals(scale, observedFontScale, "Android font_scale configuration should reach Compose")

                val expectedTexts = listOf(
                    ListItemTextSlot.Header to "Account and notifications",
                    ListItemTextSlot.Footer to "Changes apply to all your devices the next time they connect.",
                    ListItemTextSlot.Title to "Language",
                    ListItemTextSlot.Value to "English",
                    ListItemTextSlot.Title to "Preferred region",
                    ListItemTextSlot.Value to "Australia",
                    ListItemTextSlot.Title to "Notifications for team changes",
                    ListItemTextSlot.Subtitle to "Sent to every coach of the team",
                    ListItemTextSlot.Value to "Only on weekdays",
                    ListItemTextSlot.Title to "Remind me before each session",
                    ListItemTextSlot.Subtitle to "One hour before it starts",
                )
                val sectionRect = requireNotNull(observer.sectionBounds)
                for (key in expectedTexts) {
                    val layout = requireNotNull(observer.layouts[key]) { "Missing layout for $key at scale=$scale" }
                    assertFalse(layout.hasVisualOverflow, "$key overflowed at scale=$scale")
                    assertFalse(layout.didOverflowWidth, "$key width-overflowed at scale=$scale")
                    assertFalse(layout.didOverflowHeight, "$key height-overflowed at scale=$scale")
                    for (line in 0 until layout.lineCount) {
                        assertFalse(layout.isLineEllipsized(line), "$key ellipsized line $line at scale=$scale")
                    }
                    val bounds = requireNotNull(observer.textBounds[key]) { "Missing bounds for $key at scale=$scale" }
                    val container = when (key.first) {
                        ListItemTextSlot.Header, ListItemTextSlot.Footer -> sectionRect
                        else -> {
                            val rowTitle = when (key.second) {
                                "Language", "English" -> "Language"
                                "Preferred region", "Australia" -> "Preferred region"
                                "Notifications for team changes", "Sent to every coach of the team", "Only on weekdays" -> "Notifications for team changes"
                                else -> "Remind me before each session"
                            }
                            requireNotNull(observer.rowBounds[rowTitle])
                        }
                    }
                    assertTrue(bounds.left >= container.left - 1f, "$key left ${bounds.left} < ${container.left} at scale=$scale")
                    assertTrue(bounds.right <= container.right + 1f, "$key right ${bounds.right} > ${container.right} at scale=$scale")
                    assertTrue(bounds.top >= container.top - 1f, "$key top ${bounds.top} < ${container.top} at scale=$scale")
                    assertTrue(bounds.bottom <= container.bottom + 1f, "$key bottom ${bounds.bottom} > ${container.bottom} at scale=$scale")
                }

                // Short row: value stays beside title at default scale 1.0, and does not overlap at 2.0
                // (stays beside if both fit, or moves cleanly below).
                val langTitle = observer.textBounds.getValue(ListItemTextSlot.Title to "Language")
                val langValue = observer.textBounds.getValue(ListItemTextSlot.Value to "English")
                if (scale == 1.0f) {
                    assertTrue(langValue.left >= langTitle.right - 1f, "English should stay beside Language at scale=1.0: $langTitle vs $langValue")
                    assertTrue(langValue.top < langTitle.bottom && langValue.bottom > langTitle.top, "English should align on same line as Language")
                } else {
                    assertTrue(
                        langValue.left >= langTitle.right - 1f || langValue.top >= langTitle.bottom - 1f,
                        "English must not overlap Language at scale=2.0: $langTitle vs $langValue",
                    )
                }

                // Medium row: side-by-side at 1.0, moves below title when 2.0 font_scale exceeds one line.
                val regionTitle = observer.textBounds.getValue(ListItemTextSlot.Title to "Preferred region")
                val regionValue = observer.textBounds.getValue(ListItemTextSlot.Value to "Australia")
                if (scale == 1.0f) {
                    assertTrue(regionValue.left >= regionTitle.right - 1f, "Australia should stay beside Preferred region at scale=1.0")
                } else {
                    assertTrue(regionValue.top >= regionTitle.bottom - 1f, "Australia should move below Preferred region at scale=2.0: $regionTitle vs $regionValue")
                }

                // Long row: value goes below title at both 1.0 and 2.0.
                val longTitle = observer.textBounds.getValue(ListItemTextSlot.Title to "Notifications for team changes")
                val longValue = observer.textBounds.getValue(ListItemTextSlot.Value to "Only on weekdays")
                assertTrue(
                    longValue.top >= longTitle.bottom - 1f,
                    "Long value should move below title at scale=$scale: title=$longTitle value=$longValue",
                )
            }
        } finally {
            RuntimeEnvironment.setFontScale(originalFontScale)
        }
    }

    @Test
    fun ac6MergedAccessibilityTreeHasEachRowAsOneElementAndHeaderAsHeading() = runComposeUiTest {
        var switchOn by mutableStateOf(false)
        setContent {
            MaterialTheme(TestScheme) {
                CobraThemeFromMaterial {
                    CobraSection(header = "Preferences") {
                        CobraListItem("Plain row", Modifier.testTag("plain"), subtitle = "Detail line")
                        CobraListItem("Language", Modifier.testTag("value"), trailing = CobraListItemTrailing.Value("English", disclosure = true), onClick = {})
                        CobraListItem("Metric", Modifier.testTag("selected"), trailing = CobraListItemTrailing.Checkmark, selected = true, onClick = {})
                        CobraListItem("Checkmark only", Modifier.testTag("checkmark-only"), trailing = CobraListItemTrailing.Checkmark, selected = false, onClick = {})
                        CobraListItem("Locked", Modifier.testTag("disabled"), enabled = false, onClick = {})
                        CobraListItem(
                            "Reminders",
                            Modifier.testTag("switch"),
                            subtitle = "Before training",
                            trailing = CobraListItemTrailing.Switch(switchOn) { switchOn = it },
                        )
                    }
                }
            }
        }

        // Header is a heading.
        onNode(isHeading()).assertIsDisplayed()
        assertEquals("Preferences", onNode(isHeading()).fetchSemanticsNode().config[SemanticsProperties.Text].single().text)

        // Plain row: one merged element with title and subtitle, no button role.
        val plainNode = onNodeWithTag("plain").fetchSemanticsNode()
        assertEquals(listOf("Plain row", "Detail line"), plainNode.config[SemanticsProperties.Text].map { it.text })
        assertNull(plainNode.config.getOrNull(SemanticsProperties.Role))
        onAllNodesWithText("Detail line").assertCountEquals(1)

        // Value row: one merged element with title, Role.Button, and StateDescription == value.
        val valueNode = onNodeWithTag("value").fetchSemanticsNode()
        assertEquals(listOf("Language"), valueNode.config[SemanticsProperties.Text].map { it.text })
        assertEquals("English", valueNode.config[SemanticsProperties.StateDescription])
        assertEquals(Role.Button, valueNode.config[SemanticsProperties.Role])

        // Selected row and checkmark-only row both expose Selected == true, Role.Button.
        val selectedNode = onNodeWithTag("selected").fetchSemanticsNode()
        assertEquals(true, selectedNode.config[SemanticsProperties.Selected])
        assertEquals(Role.Button, selectedNode.config[SemanticsProperties.Role])
        val checkmarkOnlyNode = onNodeWithTag("checkmark-only").fetchSemanticsNode()
        assertEquals(true, checkmarkOnlyNode.config[SemanticsProperties.Selected])
        assertEquals(Role.Button, checkmarkOnlyNode.config[SemanticsProperties.Role])

        // Disabled row: Disabled present.
        val disabledNode = onNodeWithTag("disabled").fetchSemanticsNode()
        assertTrue(SemanticsProperties.Disabled in disabledNode.config)

        // Switch row: single toggleable element with Role.Switch, title+subtitle, and activation toggles it.
        onAllNodes(isToggleable()).assertCountEquals(1)
        val switchNode = onNodeWithTag("switch").fetchSemanticsNode()
        assertEquals(listOf("Reminders", "Before training"), switchNode.config[SemanticsProperties.Text].map { it.text })
        assertEquals(Role.Switch, switchNode.config[SemanticsProperties.Role])
        assertEquals(ToggleableState.Off, switchNode.config[SemanticsProperties.ToggleableState])
        onNodeWithTag("switch").performClick().assertIsOn()
        assertTrue(switchOn)
    }
}
