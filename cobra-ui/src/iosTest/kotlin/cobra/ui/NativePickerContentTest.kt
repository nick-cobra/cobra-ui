package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Picker step content renders in the current composition and presents nothing. */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class NativePickerContentTest {
    private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")
    private val bounds = LocalDate(2026, 8, 1)..LocalDate(2026, 8, 31)
    private val weekdays: (LocalDate) -> Boolean = {
        it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY
    }

    @OptIn(BetaInteropApi::class)
    private class PresentationSpy : UIViewController(nibName = null, bundle = null) {
        var presentations = 0
        override fun presentViewController(viewControllerToPresent: UIViewController, animated: Boolean, completion: (() -> Unit)?) {
            presentations++
        }
    }

    private class TestOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private fun withSpyHost(test: (PresentationSpy) -> Unit) {
        val spy = PresentationSpy()
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = spy
        window.hidden = false
        try {
            test(spy)
        } finally {
            window.hidden = true
            window.rootViewController = null
        }
    }

    // A Compose test scene cannot display a UIKit view; the real controls are exercised in a window below.
    @Composable
    private fun DateContent(
        initial: LocalDate?,
        labels: NativePickerLabels,
        bounds: ClosedRange<LocalDate>? = null,
        selectable: (LocalDate) -> Boolean = { true },
        clearActionLabel: String? = null,
        onClear: (() -> Unit)? = null,
        onPicked: (LocalDate) -> Unit,
    ) = IosDatePickerContent(
        initial = initial, labels = labels, bounds = bounds, selectable = selectable,
        clearActionLabel = clearActionLabel, onClear = onClear, onPicked = onPicked,
    ) { _, _ -> }

    @Composable
    private fun TimeContent(initial: LocalTime, labels: NativePickerLabels, onPicked: (LocalTime) -> Unit) =
        IosTimePickerContent(initial = initial, labels = labels, onPicked = onPicked) {}

    @Composable
    private fun Hosted(host: UIViewController, content: @Composable () -> Unit) {
        MaterialTheme { CompositionLocalProvider(LocalUIViewController provides host, content = content) }
    }

    @Test
    fun theDateContentPresentsNothingAndConfirmsAValidValueOnce() = withSpyHost { spy ->
        runComposeUiTest {
            val picked = mutableListOf<LocalDate>()
            setContent {
                Hosted(spy) {
                    DateContent(
                        initial = LocalDate(2026, 8, 14), labels = labels, bounds = bounds,
                        selectable = weekdays, onPicked = { picked += it },
                    )
                }
            }
            onNodeWithText("Done").performClick()
            waitForIdle()
            onNodeWithText("Done").performClick()
            onNodeWithText("Done").assertIsNotEnabled()
            onNodeWithText("Cancel").assertDoesNotExist()
            assertEquals(listOf(LocalDate(2026, 8, 14)), picked)
            assertEquals(0, spy.presentations)
        }
    }

    @Test
    fun aDisallowedInitialDateLeavesDoneDisabledWithoutSnapping() = withSpyHost { spy ->
        runComposeUiTest {
            val picked = mutableListOf<LocalDate>()
            setContent {
                Hosted(spy) {
                    DateContent(
                        initial = LocalDate(2026, 8, 15), labels = labels, bounds = bounds,
                        selectable = weekdays, onPicked = { picked += it },
                    )
                }
            }
            onNodeWithText("Done").assertIsNotEnabled()
            assertEquals(emptyList(), picked)
            assertEquals(0, spy.presentations)
        }
    }

    @Test
    fun aValueOutsideTheBoundsReconcilesToTheNearestBound() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                DateContent(
                    initial = LocalDate(2027, 1, 1), labels = labels, bounds = bounds, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Done").performClick()
        waitForIdle()

        assertEquals(listOf(LocalDate(2026, 8, 31)), picked)
    }

    @Test
    fun aBlankDateCannotBeConfirmedAndClearRunsOnce() = runComposeUiTest {
        val picked = mutableListOf<LocalDate>()
        var cleared = 0
        setContent {
            MaterialTheme {
                DateContent(
                    initial = null, labels = labels, clearActionLabel = "Clear date",
                    onClear = { cleared++ }, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Done").assertIsNotEnabled()
        onNodeWithText("Clear date").performClick()
        waitForIdle()
        onNodeWithText("Clear date").performClick()

        assertEquals(1, cleared)
        assertEquals(emptyList(), picked)
    }

    @Test
    fun aConfirmedDateCannotAlsoBeCleared() = runComposeUiTest {
        var cleared = 0
        val picked = mutableListOf<LocalDate>()
        setContent {
            MaterialTheme {
                DateContent(
                    initial = LocalDate(2026, 8, 14), labels = labels, clearActionLabel = "Clear date",
                    onClear = { cleared++ }, onPicked = { picked += it },
                )
            }
        }
        onNodeWithText("Done").performClick()
        waitForIdle()
        onNodeWithText("Clear date").performClick()

        assertEquals(0, cleared)
        assertEquals(1, picked.size)
    }

    @Test
    fun theTimeContentPresentsNothingAndConfirmsOnce() = withSpyHost { spy ->
        runComposeUiTest {
            val picked = mutableListOf<LocalTime>()
            setContent {
                Hosted(spy) { TimeContent(initial = LocalTime(18, 30), labels = labels, onPicked = { picked += it }) }
            }
            onNodeWithText("Done").performClick()
            waitForIdle()
            onNodeWithText("Done").performClick()

            assertEquals(listOf(LocalTime(18, 30)), picked)
            assertEquals(0, spy.presentations)
        }
    }

    @Test
    fun theSheetPickerIsSeenByTheSamePresentationSpy() = withSpyHost { spy ->
        runComposeUiTest {
            val owner = TestOwner()
            setContent {
                Hosted(spy) {
                    NativeTimePickerSheet(
                        title = "Time", initial = LocalTime(18, 30),
                        environment = NativePresentationEnvironment(owner, owner) { it() },
                        labels = labels, onPicked = {}, onDismissRequest = {},
                    )
                }
            }
            waitForIdle()

            // This host never takes the sheet, so the presenter may ask it again.
            assertTrue(spy.presentations > 0, "the control proves the spy would see a second sheet")
        }
    }

    @Test
    fun leavingCompositionReportsNothing() = runComposeUiTest {
        var reports = 0
        var shown by mutableStateOf(true)
        setContent {
            MaterialTheme {
                if (shown) {
                    DateContent(
                        initial = LocalDate(2026, 8, 14), labels = labels, clearActionLabel = "Clear date",
                        onClear = { reports++ }, onPicked = { reports++ },
                    )
                    TimeContent(initial = LocalTime(18, 30), labels = labels, onPicked = { reports++ })
                }
            }
        }
        waitForIdle()
        runOnIdle { shown = false }
        waitForIdle()

        assertEquals(0, reports)
    }
}
