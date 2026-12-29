package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class NativePickerContentAndroidTest {
    private val labels = NativePickerLabels("Use selection", "Dismiss", "Done")
    private val bounds = LocalDate(2026, 8, 1)..LocalDate(2026, 8, 31)
    private val weekdays: (LocalDate) -> Boolean = {
        it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY
    }

    @Test
    fun theDateContentPresentsNothingAndConfirmsAValidValueOnce() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        ShadowDialog.reset()
        setContent {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = LocalDate(2026, 8, 14), labels = labels, bounds = bounds,
                    selectable = weekdays, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Friday, August 14, 2026").assertExists()
        onNodeWithText("Use selection").performClick()
        waitForIdle()
        onNodeWithText("Use selection").assertIsNotEnabled()
        onNodeWithText("Dismiss").assertDoesNotExist()

        assertEquals(listOf(LocalDate(2026, 8, 14)), picked)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun aDisallowedInitialDateLeavesConfirmDisabledWithoutSnapping() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = LocalDate(2026, 8, 15), labels = labels, bounds = bounds,
                    selectable = weekdays, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Use selection").assertIsNotEnabled()
        assertEquals(emptyList(), picked)
    }

    @Test
    fun aValueOutsideTheBoundsReconcilesToTheNearestBound() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = LocalDate(2027, 1, 1), labels = labels, bounds = bounds, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(listOf(LocalDate(2026, 8, 31)), picked)
    }

    @Test
    fun anInitialDateWithLimitsInTheWrongOrderOpensWithNoDayChosen() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = LocalDate(2026, 12, 15), labels = labels,
                    bounds = finiteNativeDateBounds(LocalDate(2026, 12, 20), LocalDate(2026, 12, 10)),
                    onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Tuesday, December 15, 2026", substring = true)
            .assertIsDisplayed().assertIsNotEnabled().assertIsNotSelected()
        onNodeWithText("Use selection").assertIsNotEnabled().performClick()
        waitForIdle()

        assertEquals(emptyList(), picked)
    }

    @Test
    fun anInitialDateRefusedAtOpeningIsNotChosenOnceTheLimitsAreBackInOrder() {
        var limits by mutableStateOf(LocalDate(2026, 9, 25)..LocalDate(2026, 9, 10))
        aRefusedInitialDateWaitsForASelection(bounds = { limits }) {
            limits = LocalDate(2026, 9, 10)..LocalDate(2026, 9, 25)
        }
    }

    @Test
    fun anInitialDateRefusedAtOpeningIsNotChosenOnceTheRuleAllowsIt() {
        var refused by mutableStateOf<LocalDate?>(LocalDate(2026, 9, 18))
        aRefusedInitialDateWaitsForASelection(selectable = { it != refused }) { refused = null }
    }

    /** [allow] lets September 18 be chosen. The calendar opens on that day's month, not on the current one. */
    private fun aRefusedInitialDateWaitsForASelection(
        bounds: () -> ClosedRange<LocalDate>? = { null },
        selectable: (LocalDate) -> Boolean = { true },
        allow: () -> Unit,
    ) = runComposeUiTest {
        val initial = LocalDate(2026, 9, 18)
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = initial, labels = labels, bounds = bounds(), selectable = selectable,
                    onPicked = { picked += it },
                )
            }
        }
        val day = onNodeWithText("Friday, September 18, 2026", substring = true)
        day.assertIsDisplayed().assertIsNotEnabled().assertIsNotSelected()

        runOnIdle(allow)
        waitForIdle()
        day.assertIsDisplayed().assertIsEnabled().assertIsNotSelected()
        onNodeWithText("Use selection").assertIsNotEnabled()

        day.performClick()
        waitForIdle()
        onNodeWithText("Use selection").performClick()
        waitForIdle()
        assertEquals(listOf(initial), picked)
    }

    @Test
    fun aBlankDateCannotBeConfirmedAndClearRunsOnce() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        var cleared = 0
        setContent {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = null, labels = labels, clearActionLabel = "Clear date",
                    onClear = { cleared++ }, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Use selection").assertIsNotEnabled()
        onNodeWithText("Clear date").performClick()
        waitForIdle()
        onNodeWithText("Clear date").performClick()

        assertEquals(1, cleared)
        assertEquals(emptyList(), picked)
    }

    @Test
    fun theActionsStayReachableInAShortSurfaceAndInsideAScrollingHost() = runComposeUiTest {
        var scrolling by mutableStateOf(false)
        setContent {
            MaterialTheme {
                if (scrolling) {
                    Column(Modifier.width(400.dp).height(480.dp).verticalScroll(rememberScrollState())) {
                        NativeDatePickerContent(initial = LocalDate(2026, 8, 14), labels = labels, onPicked = {})
                    }
                } else {
                    Column(Modifier.width(400.dp).height(420.dp)) {
                        NativeDatePickerContent(initial = LocalDate(2026, 8, 14), labels = labels, onPicked = {})
                    }
                }
            }
        }
        onNodeWithText("Use selection").assertIsDisplayed()
        runOnIdle { scrolling = true }
        onNodeWithText("Friday, August 14, 2026").assertIsDisplayed()
        onNodeWithText("Use selection").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theTimeContentPresentsNothingAndConfirmsOnce() = runComposeUiTest {
        val picked = mutableListOf<LocalTime>()
        ShadowDialog.reset()
        setContent {
            MaterialTheme {
                NativeTimePickerContent(
                    initial = LocalTime(18, 30), labels = labels, androidUses24HourClock = true,
                    onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Use selection").performClick()
        waitForIdle()
        onNodeWithText("Use selection").assertIsNotEnabled()
        onNodeWithText("Dismiss").assertDoesNotExist()

        assertEquals(listOf(LocalTime(18, 30)), picked)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun theTimeContentReturnsWholeMinutes() = runComposeUiTest {
        val picked = mutableListOf<LocalTime>()
        setContent {
            MaterialTheme {
                NativeTimePickerContent(
                    initial = LocalTime(9, 41, 23, 482_000_000), labels = labels, androidUses24HourClock = true,
                    onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(listOf(LocalTime(9, 41)), picked)
    }

    @Test
    fun leavingCompositionReportsNothing() = runComposeUiTest {
        var reports = 0
        var shown by mutableStateOf(true)
        setContent {
            MaterialTheme {
                if (shown) {
                    NativeTimePickerContent(initial = LocalTime(18, 30), labels = labels, onPicked = { reports++ })
                }
            }
        }
        waitForIdle()
        runOnIdle { shown = false }
        waitForIdle()

        assertEquals(0, reports)
    }
}
