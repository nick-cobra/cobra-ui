package cobra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAccessibilityTraitHeader
import platform.UIKit.UIAccessibilityTraitSelected
import platform.UIKit.UIContentSizeCategoryAccessibilityExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UISwitch
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.accessibilityActivate
import platform.UIKit.accessibilityElements
import platform.UIKit.accessibilityLabel
import platform.UIKit.accessibilityTraits
import platform.UIKit.accessibilityValue
import platform.UIKit.isAccessibilityElement
import platform.darwin.NSObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val IosTestIcon = NativeIcon(
    symbol = "bell.fill",
    image = ImageVector.Builder("unused", 24.dp, 24.dp, 24f, 24f).path(fill = SolidColor(Color.Black)) {
        moveTo(0f, 0f)
        lineTo(1f, 1f)
    }.build(),
)

private class IosRecordingLayoutObserver : ListItemLayoutObserver {
    val layouts = mutableMapOf<Pair<ListItemTextSlot, String>, TextLayoutResult>()
    private val textCoords = mutableMapOf<Pair<ListItemTextSlot, String>, LayoutCoordinates>()
    private val rowCoords = mutableMapOf<String, LayoutCoordinates>()
    private var sectionCoords: LayoutCoordinates? = null
    var separatorYPositions: List<Int> = emptyList()
        private set
    var separatorStartInsets: List<Int> = emptyList()
        private set

    private fun LayoutCoordinates.rect(): Rect {
        var x = 0f
        var y = 0f
        var current: LayoutCoordinates? = this
        while (current != null) {
            val pos = current.positionInParent()
            x += pos.x
            y += pos.y
            current = current.parentLayoutCoordinates
        }
        return Rect(Offset(x, y), size.toSize())
    }

    fun textBounds(key: Pair<ListItemTextSlot, String>): Rect? = textCoords[key]?.takeIf { it.isAttached }?.rect()
    fun rowBounds(title: String): Rect? = rowCoords[title]?.takeIf { it.isAttached }?.rect()
    val sectionBounds: Rect? get() = sectionCoords?.takeIf { it.isAttached }?.rect()

    override fun onTextLayout(slot: ListItemTextSlot, text: String, result: TextLayoutResult) {
        layouts[slot to text] = result
    }

    override fun onTextCoordinates(slot: ListItemTextSlot, text: String, coordinates: LayoutCoordinates) {
        textCoords[slot to text] = coordinates
    }

    override fun onRowCoordinates(title: String, coordinates: LayoutCoordinates) {
        rowCoords[title] = coordinates
    }

    override fun onSectionCoordinates(coordinates: LayoutCoordinates) {
        sectionCoords = coordinates
    }

    override fun onSeparators(yPositions: List<Int>, startInsets: List<Int>) {
        separatorYPositions = yPositions
        separatorStartInsets = startInsets
    }
}

private fun PixelMap.countNear(target: Color, tolerance: Float = 0.05f): Int =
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

private fun PixelMap.hasHorizontalLineNear(
    y: Int,
    xStart: Int,
    xEnd: Int,
    expected: Color,
    tolerance: Float = 0.06f,
): Boolean {
    val xs = xStart.coerceIn(0, width - 1) until xEnd.coerceIn(0, width)
    if (xs.isEmpty()) return false
    for (row in (y - 1).coerceAtLeast(0)..(y + 1).coerceAtMost(height - 1)) {
        val matching = xs.count { x ->
            val c = this[x, row]
            abs(c.red - expected.red) <= tolerance &&
                abs(c.green - expected.green) <= tolerance &&
                abs(c.blue - expected.blue) <= tolerance
        }
        if (matching >= xs.count() * 0.85) return true
    }
    return false
}

@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class CobraSectionIosTest {
    private val lightState = resolveIosCobraThemeState(
        traits = UITraitCollection.traitCollectionWithUserInterfaceStyle(UIUserInterfaceStyle.UIUserInterfaceStyleLight),
    )

    @Test
    fun ac1AndAc3TrailingPartsAndRowStateLooksMatchPlatformColours() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(
                LocalCobraColors provides lightState.colors,
                LocalCobraTypography provides lightState.typography,
                LocalCobraSpacing provides lightState.spacing,
                LocalCobraAppearance provides lightState.appearance,
            ) {
                Box(Modifier.width(360.dp).background(lightState.colors.groupedBackground).padding(vertical = 8.dp)) {
                    CobraSection(header = "Account", footer = "Synced automatically.") {
                        CobraListItem("Normal", Modifier.testTag("normal"), icon = IosTestIcon, onClick = {})
                        CobraListItem("Disclosure", Modifier.testTag("disclosure"), trailing = CobraListItemTrailing.Disclosure, onClick = {})
                        CobraListItem("Checked", Modifier.testTag("checked"), trailing = CobraListItemTrailing.Checkmark, onClick = {})
                        CobraListItem("Value", Modifier.testTag("value"), subtitle = "Sub line", trailing = CobraListItemTrailing.Value("English", disclosure = true), onClick = {})
                        CobraListItem("Selected", Modifier.testTag("selected"), icon = IosTestIcon, selected = true, onClick = {})
                        CobraListItem("Disabled", Modifier.testTag("disabled"), icon = IosTestIcon, enabled = false, onClick = {})
                        CobraListItem("Sign out", Modifier.testTag("destructive"), icon = IosTestIcon, role = NativeButtonRole.Destructive, onClick = {})
                    }
                }
            }
        }

        // Header heading semantics and non-zero sizes for all rows.
        assertEquals("Account", onNode(isHeading()).fetchSemanticsNode().config[SemanticsProperties.Text].single().text)
        for (tag in listOf("normal", "disclosure", "checked", "value", "selected", "disabled", "destructive")) {
            val bounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.width > 0f && bounds.height >= 44f, "$tag bounds=$bounds")
        }

        val normalBefore = onNodeWithTag("normal").captureToImage().toPixelMap()
        val disclosurePixels = onNodeWithTag("disclosure").captureToImage().toPixelMap()
        val checkedPixels = onNodeWithTag("checked").captureToImage().toPixelMap()
        val selectedPixels = onNodeWithTag("selected").captureToImage().toPixelMap()
        val disabledPixels = onNodeWithTag("disabled").captureToImage().toPixelMap()
        val destructivePixels = onNodeWithTag("destructive").captureToImage().toPixelMap()

        // Disclosure draws chevron in the trailing region.
        val trailingNonBg = (disclosurePixels.width - 40 until disclosurePixels.width).sumOf { x ->
            (0 until disclosurePixels.height).count { y ->
                disclosurePixels[x, y] != lightState.colors.secondaryGroupedBackground
            }
        }
        assertTrue(trailingNonBg > 10, "iOS Disclosure should draw chevron")

        // Checkmark draws in platform accent colour.
        assertTrue(checkedPixels.countNear(lightState.colors.accent) > 10, "Checkmark should use accent colour")

        // Selected row uses accent-tinted background distinct from normal (sample right half away from the blue icon).
        val expectedSelectedBg = lightState.colors.accent.copy(alpha = 0.14f)
            .compositeOver(lightState.colors.secondaryGroupedBackground)
        val normalRightSelected = (normalBefore.width / 2 until normalBefore.width).sumOf { x ->
            (0 until normalBefore.height).count { y ->
                val c = normalBefore[x, y]
                abs(c.red - expectedSelectedBg.red) <= 0.05f &&
                    abs(c.green - expectedSelectedBg.green) <= 0.05f &&
                    abs(c.blue - expectedSelectedBg.blue) <= 0.05f
            }
        }
        assertTrue(selectedPixels.countNear(expectedSelectedBg) > 500, "Selected row should show tinted background")
        assertEquals(0, normalRightSelected, "Normal row background should not be tinted")

        // Destructive row draws in platform destructive colour.
        assertTrue(destructivePixels.countNear(lightState.colors.destructive) > 20, "Destructive row should use destructive colour")
        assertEquals(0, normalBefore.countNear(lightState.colors.destructive))

        // Disabled row differs from normal (muted label/icon).
        assertTrue(disabledPixels.diffPixels(normalBefore) > 200, "Disabled row must look different from normal")

        // Pressed row draws platform fill colour over background while held down.
        onNodeWithTag("normal").performTouchInput { down(center) }
        waitForIdle()
        val pressedPixels = onNodeWithTag("normal").captureToImage().toPixelMap()
        onNodeWithTag("normal").performTouchInput { up() }
        val expectedPressedBg = lightState.colors.fill.compositeOver(lightState.colors.secondaryGroupedBackground)
        assertTrue(pressedPixels.countNear(expectedPressedBg) > 500, "Pressed row should show fill background")
        assertTrue(pressedPixels.diffPixels(normalBefore) > 500)
    }

    @Test
    fun ac2ClicksCallbackReplacementSwitchRowDisabledAndRefusedCombination() {
        runComposeUiTest {
            val clickLog = mutableListOf<String>()
            var clickVersion by mutableStateOf("first")
            var enabled by mutableStateOf(true)
            setContent {
                CompositionLocalProvider(
                    LocalCobraColors provides lightState.colors,
                    LocalCobraTypography provides lightState.typography,
                    LocalCobraSpacing provides lightState.spacing,
                ) {
                    val currentClick = clickVersion
                    Box(Modifier.width(360.dp)) {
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
                        }
                    }
                }
            }

            assertNull(onNodeWithTag("static-row").fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))

            onNodeWithTag("click-row").performTouchInput { click() }
            assertEquals(listOf("first"), clickLog)
            clickVersion = "second"
            waitForIdle()
            onNodeWithTag("click-row").performTouchInput { click() }
            assertEquals(listOf("first", "second"), clickLog)

            enabled = false
            waitForIdle()
            onNodeWithTag("click-row").assertIsNotEnabled().performTouchInput { click() }
            assertEquals(2, clickLog.size)
        }

        // Switch row in a real ComposeUIViewController window (mounts UIKit UISwitch):
        // verifies callback replacement, single delivery, disabled state and single accessibility element.
        val switchLog = mutableListOf<String>()
        var switchVersion by mutableStateOf("first")
        var checked by mutableStateOf(false)
        var switchEnabled by mutableStateOf(true)
        composeWindow(
            content = {
                CobraTheme {
                    val currentSwitch = switchVersion
                    CobraSection(header = "Account") {
                        CobraListItem(
                            title = "Checkmark only",
                            trailing = CobraListItemTrailing.Checkmark,
                            selected = false,
                            onClick = {},
                        )
                        CobraListItem(
                            title = "Notifications",
                            trailing = CobraListItemTrailing.Switch(checked) {
                                switchLog += "$currentSwitch:$it"
                                checked = it
                            },
                            enabled = switchEnabled,
                        )
                    }
                }
            },
        ) {
            fun UIView.switches(): List<UISwitch> =
                listOfNotNull(this as? UISwitch) + subviews.flatMap { (it as UIView).switches() }

            val visited = mutableSetOf<NSObject>()
            fun collectAccessible(node: Any?): List<NSObject> {
                val obj = node as? NSObject ?: return emptyList()
                if (!visited.add(obj)) return emptyList()
                if (obj.isAccessibilityElement) return listOf(obj)
                val children = obj.accessibilityElements ?: (obj as? UIView)?.subviews.orEmpty()
                return children.flatMap { collectAccessible(it) }
            }

            val mountedSwitch = window.switches().single()
            assertFalse(mountedSwitch.on)
            assertTrue(mountedSwitch.enabled)

            val allAccessible = collectAccessible(window)
            val headerElement = allAccessible.single { it.accessibilityLabel == "Account" }
            assertTrue(
                (headerElement.accessibilityTraits and UIAccessibilityTraitHeader) != 0uL,
                "Section header must carry UIAccessibilityTraitHeader",
            )

            val checkmarkElement = allAccessible.single { it.accessibilityLabel == "Checkmark only" }
            assertTrue(
                (checkmarkElement.accessibilityTraits and UIAccessibilityTraitSelected) != 0uL,
                "Checkmark row must expose UIAccessibilityTraitSelected even when selected=false",
            )

            val switchElements = allAccessible.filter { it.accessibilityLabel == "Notifications" }
            assertEquals(1, switchElements.size, "Switch row must be one accessibility element")
            val element = switchElements.single()
            assertEquals("0", element.accessibilityValue)

            assertTrue(element.accessibilityActivate())
            settle()
            assertEquals(listOf("first:true"), switchLog)
            assertTrue(mountedSwitch.on)
            assertEquals("1", element.accessibilityValue)

            switchVersion = "second"
            settle()
            assertTrue(element.accessibilityActivate())
            settle()
            assertEquals(listOf("first:true", "second:false"), switchLog)
            assertFalse(mountedSwitch.on)

            switchEnabled = false
            settle()
            assertFalse(mountedSwitch.enabled)
            element.accessibilityActivate()
            settle()
            assertEquals(2, switchLog.size, "Disabled switch row must report nothing")
        }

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
    fun ac4SeparatorsForOneRowThreeRowsAndAfterRemovingLastRowAndStartingAtTitle() = runComposeUiTest {
        var rowCount by mutableStateOf(1)
        val observer = IosRecordingLayoutObserver()
        val expectedSeparator = lightState.colors.separator.compositeOver(lightState.colors.secondaryGroupedBackground)
        setContent {
            CompositionLocalProvider(
                LocalCobraColors provides lightState.colors,
                LocalCobraTypography provides lightState.typography,
                LocalCobraSpacing provides lightState.spacing,
                LocalListItemLayoutObserver provides observer,
            ) {
                Box(Modifier.width(360.dp).background(lightState.colors.groupedBackground)) {
                    CobraSection(modifier = Modifier.testTag("section")) {
                        CobraListItem("First", Modifier.testTag("row-1"), icon = IosTestIcon)
                        if (rowCount >= 2) CobraListItem("Second", Modifier.testTag("row-2"))
                        if (rowCount >= 3) CobraListItem("Third", Modifier.testTag("row-3"))
                    }
                }
            }
        }

        fun assertSeparatorPixels(presentBetween1And2: Boolean, presentBetween2And3: Boolean) {
            val sectionBounds = onNodeWithTag("section").fetchSemanticsNode().boundsInRoot
            val r1 = onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot
            val cardInsetLeft = (r1.left - sectionBounds.left).toInt()
            val pixels = onNodeWithTag("section").captureToImage().toPixelMap()
            val r1Bottom = (r1.bottom - sectionBounds.top).toInt()
            val xTitleStartNoIcon = cardInsetLeft + 24
            val xTitleStartWithIcon = cardInsetLeft + 70
            val xNearEnd = (r1.right - sectionBounds.left).toInt() - 12

            val expectedCount = (if (presentBetween1And2) 1 else 0) + (if (presentBetween2And3) 1 else 0)
            assertEquals(
                expectedCount,
                observer.separatorYPositions.size,
                "Expected $expectedCount separator slot(s) for rowCount=$rowCount, got ${observer.separatorYPositions}",
            )

            // Never a separator above row 1.
            val r1Top = (r1.top - sectionBounds.top).toInt()
            assertFalse(
                pixels.hasHorizontalLineNear(r1Top, xTitleStartWithIcon, xNearEnd, expectedSeparator),
                "No separator above first row (rowCount=$rowCount)",
            )

            // Between row 1 and row 2: row 1 has an icon, so separator starts at title (past icon), not at leading inset.
            if (presentBetween1And2) {
                assertEquals(r1Bottom, observer.separatorYPositions[0], "First separator y must sit directly below row 1")
                assertTrue(
                    observer.separatorStartInsets[0] > 40,
                    "Separator under icon row must start past icon, got ${observer.separatorStartInsets[0]}",
                )
                assertTrue(
                    pixels.hasHorizontalLineNear(r1Bottom, xTitleStartWithIcon, xNearEnd, expectedSeparator),
                    "Separator missing between row 1 and 2 (rowCount=$rowCount)",
                )
                assertFalse(
                    pixels.hasHorizontalLineNear(r1Bottom, cardInsetLeft + 2, cardInsetLeft + 20, expectedSeparator),
                    "Separator should start at title, not under the icon (rowCount=$rowCount)",
                )
            } else {
                assertEquals(r1.height.toInt(), sectionBounds.height.toInt(), "Single-row section must not reserve separator height")
                assertFalse(
                    pixels.hasHorizontalLineNear(r1Bottom - 1, xTitleStartWithIcon, xNearEnd, expectedSeparator),
                    "Stray separator below sole row (rowCount=$rowCount)",
                )
            }

            if (rowCount >= 2) {
                val r2 = onNodeWithTag("row-2").fetchSemanticsNode().boundsInRoot
                val r2Bottom = (r2.bottom - sectionBounds.top).toInt()
                if (presentBetween2And3) {
                    assertEquals(r2Bottom, observer.separatorYPositions[1], "Second separator y must sit directly below row 2")
                    assertTrue(
                        observer.separatorStartInsets[1] < observer.separatorStartInsets[0],
                        "No-icon row separator inset (${observer.separatorStartInsets[1]}) should be smaller than icon row (${observer.separatorStartInsets[0]})",
                    )
                    assertTrue(
                        pixels.hasHorizontalLineNear(r2Bottom, xTitleStartNoIcon, xNearEnd, expectedSeparator),
                        "Separator missing between row 2 and 3",
                    )
                } else {
                    assertEquals(
                        r1.height.toInt() + 1 + r2.height.toInt(),
                        sectionBounds.height.toInt(),
                        "Removing third row must shrink section to 2 rows + 1 separator (no leftover separator height)",
                    )
                    assertFalse(
                        pixels.hasHorizontalLineNear(r2Bottom - 1, xTitleStartNoIcon, xNearEnd, expectedSeparator),
                        "Leftover separator after removing third row",
                    )
                }
            }
            if (rowCount >= 3) {
                val r2 = onNodeWithTag("row-2").fetchSemanticsNode().boundsInRoot
                val r3 = onNodeWithTag("row-3").fetchSemanticsNode().boundsInRoot
                val r3Bottom = (r3.bottom - sectionBounds.top).toInt()
                assertEquals(
                    r1.height.toInt() + 1 + r2.height.toInt() + 1 + r3.height.toInt(),
                    sectionBounds.height.toInt(),
                    "Three-row section height must equal 3 rows + 2 separators",
                )
                assertFalse(
                    pixels.hasHorizontalLineNear(r3Bottom - 1, xTitleStartNoIcon, xNearEnd, expectedSeparator),
                    "No separator below last of three rows",
                )
            }
        }

        // 1 row -> 0 separators.
        assertSeparatorPixels(presentBetween1And2 = false, presentBetween2And3 = false)

        // 3 rows -> 2 separators.
        rowCount = 3
        waitForIdle()
        assertSeparatorPixels(presentBetween1And2 = true, presentBetween2And3 = true)

        // Remove last of 3 rows -> 1 separator, none left over below row 2.
        rowCount = 2
        waitForIdle()
        assertSeparatorPixels(presentBetween1And2 = true, presentBetween2And3 = false)
    }

    @Test
    fun ac5NoOverflowOrEllipsisIn320DpWindowAtDefaultAndLargestTextSize() {
        val categories = listOf(
            UIContentSizeCategoryLarge!! to true,
            UIContentSizeCategoryAccessibilityExtraExtraExtraLarge!! to false,
        )
        for ((category, expectShortSideBySide) in categories) {
            val observer = IosRecordingLayoutObserver()
            composeWindow(
                content = {
                    CobraTheme {
                        CompositionLocalProvider(LocalListItemLayoutObserver provides observer) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(CobraTheme.colors.groupedBackground)
                                    .verticalScroll(rememberScrollState()),
                            ) {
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
                },
                width = 320.0,
                height = 1400.0,
            ) {
                setTextSize(category)

                val expectedTexts = listOf(
                    ListItemTextSlot.Header to "Account and notifications",
                    ListItemTextSlot.Footer to "Changes apply to all your devices the next time they connect.",
                    ListItemTextSlot.Title to "Language",
                    ListItemTextSlot.Value to "English",
                    ListItemTextSlot.Title to "Notifications for team changes",
                    ListItemTextSlot.Subtitle to "Sent to every coach of the team",
                    ListItemTextSlot.Value to "Only on weekdays",
                    ListItemTextSlot.Title to "Remind me before each session",
                    ListItemTextSlot.Subtitle to "One hour before it starts",
                )
                val sectionRect = assertNotNull(observer.sectionBounds)
                for (key in expectedTexts) {
                    val layout = assertNotNull(observer.layouts[key], "Missing layout for $key at $category")
                    assertFalse(layout.hasVisualOverflow, "$key overflowed at $category")
                    assertFalse(layout.didOverflowWidth, "$key width-overflowed at $category")
                    assertFalse(layout.didOverflowHeight, "$key height-overflowed at $category")
                    for (line in 0 until layout.lineCount) {
                        assertFalse(layout.isLineEllipsized(line), "$key ellipsized line $line at $category")
                    }
                    val bounds = assertNotNull(observer.textBounds(key), "Missing bounds for $key at $category")
                    val container = when (key.first) {
                        ListItemTextSlot.Header, ListItemTextSlot.Footer -> sectionRect
                        else -> {
                            val rowTitle = when (key.second) {
                                "Language", "English" -> "Language"
                                "Notifications for team changes", "Sent to every coach of the team", "Only on weekdays" -> "Notifications for team changes"
                                else -> "Remind me before each session"
                            }
                            assertNotNull(observer.rowBounds(rowTitle))
                        }
                    }
                    assertTrue(bounds.left >= container.left - 1f, "$key left ${bounds.left} < ${container.left} at $category")
                    assertTrue(bounds.right <= container.right + 1f, "$key right ${bounds.right} > ${container.right} at $category")
                    assertTrue(bounds.top >= container.top - 1f, "$key top ${bounds.top} < ${container.top} at $category")
                    assertTrue(bounds.bottom <= container.bottom + 1f, "$key bottom ${bounds.bottom} > ${container.bottom} at $category")
                }

                val langTitle = assertNotNull(observer.textBounds(ListItemTextSlot.Title to "Language"))
                val langValue = assertNotNull(observer.textBounds(ListItemTextSlot.Value to "English"))
                if (expectShortSideBySide) {
                    assertTrue(langValue.left >= langTitle.right - 1f, "English should stay beside Language at $category")
                    assertTrue(langValue.top < langTitle.bottom && langValue.bottom > langTitle.top)
                } else {
                    assertTrue(langValue.top >= langTitle.bottom - 1f, "English should move below Language at $category")
                }

                val longTitle = assertNotNull(observer.textBounds(ListItemTextSlot.Title to "Notifications for team changes"))
                val longValue = assertNotNull(observer.textBounds(ListItemTextSlot.Value to "Only on weekdays"))
                assertTrue(longValue.top >= longTitle.bottom - 1f, "Long value should move below title at $category")
            }
        }
    }
}
