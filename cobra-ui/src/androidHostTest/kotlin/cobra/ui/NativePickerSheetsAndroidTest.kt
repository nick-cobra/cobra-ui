package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativePickerSheetsAndroidTest {

    @Test
    fun dateOkEmitsTheInitialSelectionOnceAndDisablesRepeatCommit() = runComposeUiTest {
        var picked: LocalDate? = null
        var pickCount = 0
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = LocalDate(2026, 9, 18),
                    onPicked = {
                        picked = it
                        pickCount += 1
                    },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(LocalDate(2026, 9, 18), picked)
        assertEquals(1, pickCount)
        onNodeWithText("Use selection").assertIsNotEnabled()
    }

    @Test
    fun dateCancelDismissesWithoutEmittingASelection() = runComposeUiTest {
        var picked: LocalDate? = null
        var dismissCount = 0
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = LocalDate(2026, 9, 18),
                    onPicked = { picked = it },
                    onDismissRequest = { dismissCount += 1 },
                )
            }
        }
        waitForIdle()

        onNodeWithText("Dismiss").performClick()
        waitForIdle()

        assertNull(picked)
        assertEquals(1, dismissCount)
    }

    @Test
    fun dateClearActionReplacesCancelWithoutEmittingASelection() = runComposeUiTest {
        var picked: LocalDate? = null
        var clearCount = 0
        var dismissCount = 0
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Ends",
                    initial = LocalDate(2026, 9, 18),
                    clearActionLabel = "Until season ends",
                    onClear = { clearCount += 1 },
                    onPicked = { picked = it },
                    onDismissRequest = { dismissCount += 1 },
                )
            }
        }
        waitForIdle()

        onNodeWithText("Until season ends").performClick()
        waitForIdle()

        assertNull(picked)
        assertEquals(1, clearCount)
        assertEquals(0, dismissCount)
    }

    @Test
    fun dateWithNullInitialRequiresAnExplicitSelectionBeforeCommit() = runComposeUiTest {
        var picked: LocalDate? = null
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = null,
                    onPicked = { picked = it },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        onNodeWithText("Use selection").assertIsNotEnabled()
        assertNull(picked)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun anInitialDateWithLimitsInTheWrongOrderOpensWithNoDayChosen() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = LocalDate(2026, 12, 15),
                    bounds = finiteNativeDateBounds(LocalDate(2026, 12, 20), LocalDate(2026, 12, 10)),
                    onPicked = { picked += it },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        onNodeWithText("Tuesday, December 15, 2026", substring = true)
            .assertIsDisplayed().assertIsNotEnabled().assertIsNotSelected()
        onNodeWithText("Use selection").assertIsNotEnabled().performClick()
        waitForIdle()

        assertEquals(emptyList(), picked)
    }

    @Test
    fun datePickerReseedsWhenTheOwnerChangesItsInitialValue() = runComposeUiTest {
        var initial by mutableStateOf(LocalDate(2026, 9, 18))
        var picked: LocalDate? = null
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = initial,
                    onPicked = { picked = it },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        initial = LocalDate(2012, 1, 3)
        waitForIdle()
        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(LocalDate(2012, 1, 3), picked)
    }

    @Test
    fun dateConfirmDisablesAndRefusesPickWhenAvailabilityChangesWhileOpen() = runComposeUiTest {
        var allowed by mutableStateOf(true)
        var picked: LocalDate? = null
        val target = LocalDate(2026, 9, 18)
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = target,
                    selectable = { allowed },
                    onPicked = { picked = it },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        allowed = false
        waitForIdle()
        onNodeWithText("Use selection").assertIsNotEnabled()
        assertNull(picked)
    }

    @Test
    fun extendingBoundsPreservesValidPendingDateSelection() = runComposeUiTest {
        var bounds by mutableStateOf(LocalDate(2026, 9, 1)..LocalDate(2026, 9, 20))
        var picked: LocalDate? = null
        val target = LocalDate(2026, 9, 18)
        setContent {
            MaterialTheme {
                NativeDatePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Date",
                    initial = target,
                    bounds = bounds,
                    onPicked = { picked = it },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        bounds = LocalDate(2026, 9, 1)..LocalDate(2026, 9, 30)
        waitForIdle()
        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(target, picked)
    }

    @Test
    fun timeOkEmitsThePendingTimeOnceAndKeepsMaterialTitle() = runComposeUiTest {
        var picked: LocalTime? = null
        var pickCount = 0
        setContent {
            MaterialTheme {
                NativeTimePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Start",
                    initial = LocalTime(18, 5),
                    androidUses24HourClock = true,
                    onPicked = {
                        picked = it
                        pickCount += 1
                    },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        onNodeWithText("Start").assertExists()
        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(LocalTime(18, 5), picked)
        assertEquals(1, pickCount)
        onNodeWithText("Use selection").assertIsNotEnabled()
    }

    @Test
    fun timeOkEmitsWholeMinutes() = runComposeUiTest {
        val picked = mutableListOf<LocalTime>()
        setContent {
            MaterialTheme {
                NativeTimePickerSheet(
                    environment = rememberNativePresentationEnvironment { it() },
                    labels = NativePickerLabels("Use selection", "Dismiss", "Done"),
                    title = "Start",
                    initial = LocalTime(9, 41, 23, 482_000_000),
                    androidUses24HourClock = true,
                    onPicked = { picked += it },
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()

        onNodeWithText("Use selection").performClick()
        waitForIdle()

        assertEquals(listOf(LocalTime(9, 41)), picked)
    }
}
