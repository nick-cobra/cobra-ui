package cobra.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What a presenter does when its alert leaves with one below it. The sample's StackedDismissalTests
 * have UIKit itself present and dismiss the alerts, which needs an app.
 */
@OptIn(ExperimentalTestApi::class)
class IosStackedDismissalTest {
    @Test
    fun anAlertThatLeftWithAnotherIsPresentedAgainAndOnlyTheNewOneAnswers() = runComposeUiTest {
        val uiKit = HeldAlertUIKit()
        val presenter = uiKit.presenter()
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            NativeAlertPresentation(
                title = "Upper",
                text = null,
                confirm = NativeDialogAction("OK") { received += "confirm" },
                additional = null,
                dismiss = null,
                onDismissRequest = { received += "request" },
                presenter = remember { presenter },
            )
        }
        val frames = { repeat(3) { mainClock.advanceTimeByFrame() } }
        frames()
        val first = uiKit.alerts.single()
        uiKit.show(first)
        frames()
        presenter.leftWith(listOf(first))
        first.dismissViewControllerAnimated(true, completion = null)
        first.confirm()
        frames()

        assertEquals(1, presenter.timesLost)
        assertEquals(listOf("present Upper", "shown Upper", "dismiss Upper", "present Upper"), uiKit.events)
        assertEquals(emptyList(), received)
        uiKit.show(uiKit.alerts.last())
        frames()
        uiKit.alerts.forEach { it.confirm() }
        assertEquals(listOf("confirm"), received)
    }

    @Test
    fun anAlertIsLostOnlyWhenItLeavesWithoutItsOwnScreen() {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        val lower = uiKit.presenter().apply { present(spec("Lower"), {}, {}) }
        val upper = uiKit.childPresenter(parent = uiKit.alerts.single()).apply { present(spec("Upper"), {}, {}) }
        val (below, above) = uiKit.alerts

        lower.leftWith(listOf(above))
        upper.leftWith(listOf(above, below))
        assertEquals(listOf(0, 0), listOf(lower.timesLost, upper.timesLost))
        lower.leftWith(listOf(above, below))
        assertEquals(1, lower.timesLost)

        lower.dispose()
        upper.dispose()
        assertEquals(emptySet(), alertPresenters.intersect(setOf(lower, upper)))
    }

    private fun spec(title: String) = IosNativeAlertSpec(
        title = title, message = null,
        confirmLabel = "OK", confirmStyle = NativeDialogActionStyle.Default, confirmEnabled = true,
        additionalLabel = null, additionalStyle = null, additionalEnabled = null,
        dismissLabel = null, dismissStyle = null, dismissEnabled = null,
    )
}
