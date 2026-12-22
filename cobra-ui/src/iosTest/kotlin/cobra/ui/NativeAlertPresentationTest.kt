package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertController
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalForeignApi::class, ExperimentalTestApi::class)
class NativeAlertPresentationTest {
    @Test
    fun confirmUsesTheCurrentCompositionCallback() = assertCurrentAction("Continue")

    @Test
    fun destructiveUsesTheCurrentCompositionCallback() = assertCurrentAction("Delete draft")

    @Test
    fun cancelUsesTheCurrentCompositionCallback() = assertCurrentAction("Cancel")

    private fun assertCurrentAction(label: String) = runComposeUiTest {
        val fixture = AlertFixture()
        var revision by mutableStateOf(1)
        val received = mutableListOf<String>()
        setContent {
            val current = revision
            NativeAlertPresentation(
                title = "Choose an action",
                text = "Synthetic draft",
                confirm = NativeDialogAction("Continue") { received += "Continue:$current" },
                additional = NativeDialogAction("Delete draft", NativeDialogActionStyle.Destructive) {
                    received += "Delete draft:$current"
                },
                dismiss = NativeDialogAction("Cancel", NativeDialogActionStyle.Cancel) { received += "Cancel:$current" },
                onDismissRequest = { received += "request:$current" },
                presenter = fixture.presenter,
            )
        }
        waitForIdle()
        val original = fixture.controllers.single()
        revision = 2
        waitForIdle()
        assertSame(original, fixture.controllers.single(), "Callback changes must retain the system alert")
        fixture.actions.single().getValue(label).invoke(null)
        fixture.actions.single().getValue(label).invoke(null)
        assertEquals(listOf("$label:2"), received, "The retained controller must dispatch the current action once")
    }

    @Test
    fun leavingTheCompositionInvalidatesItsOldActions() = runComposeUiTest {
        val fixture = AlertFixture()
        var visible by mutableStateOf(true)
        var received = 0
        setContent {
            if (visible) {
                NativeAlertPresentation("Continue?", null, NativeDialogAction("Continue") { received++ },
                    null, null, {}, fixture.presenter)
            }
        }
        waitForIdle()
        val oldAction = fixture.actions.single().getValue("Continue")
        visible = false
        waitForIdle()
        oldAction(null)
        assertEquals(0, received, "A disposed composition must not dispatch its former action")
    }

    @Test
    fun replacingTheVisualSpecInvalidatesOnlyTheOldController() = runComposeUiTest {
        val fixture = AlertFixture()
        var title by mutableStateOf("First draft")
        val received = mutableListOf<String>()
        setContent {
            val current = title
            NativeAlertPresentation(current, null, NativeDialogAction("Continue") { received += current },
                null, null, {}, fixture.presenter)
        }
        waitForIdle()
        title = "Second draft"
        waitForIdle()
        assertEquals(listOf("First draft", "Second draft"), fixture.controllers.map { it.title })
        fixture.actions.first().getValue("Continue")(null)
        assertEquals(emptyList(), received)
        fixture.actions.last().getValue("Continue")(null)
        assertEquals(listOf("Second draft"), received)
    }

    @Test
    fun aSlowAlertThatUIKitTookIsNeitherRepeatedNorLost() = assertSlowAlert(answeredWhileShowing = false)

    @Test
    fun aSlowAlertCanBeAnsweredBeforeUIKitHasFinishedShowingIt() = assertSlowAlert(answeredWhileShowing = true)

    private fun assertSlowAlert(answeredWhileShowing: Boolean) = runComposeUiTest {
        val uiKit = HeldAlertUIKit()
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent { HeldAlert("First", uiKit, received) }
        repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }

        assertEquals(listOf("present First"), uiKit.events)
        assertEquals(emptyList(), received, "A slow alert is not a dismissed one")
        if (answeredWhileShowing) uiKit.alerts.single().confirm()
        uiKit.show(uiKit.alerts.single())
        repeat(2) { uiKit.alerts.single().confirm() }
        assertEquals(listOf("confirm First"), received)
        assertEquals(listOf("present First", "shown First"), uiKit.events)
    }

    @Test
    fun anAlertTakenOnTheLastAllowedFrameIsNotReportedAsDismissed() = runComposeUiTest {
        var hostChecks = 0
        // The first attempt and its 120 retries each ask for the host once.
        val uiKit = HeldAlertUIKit(hostReady = { ++hostChecks > 120 })
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent { HeldAlert("First", uiKit, received) }
        repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }

        assertEquals(121, hostChecks, "The alert must be taken on the last attempt")
        assertEquals(listOf("present First"), uiKit.events)
        assertEquals(emptyList(), received)
        uiKit.show(uiKit.alerts.single())
        uiKit.alerts.single().confirm()
        assertEquals(listOf("confirm First"), received)
    }

    @Test
    fun aChangedAlertOutlastsASlowPredecessor() = runComposeUiTest {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        var title by mutableStateOf("First")
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent { HeldAlert(title, uiKit, received) }
        mainClock.advanceTimeByFrame()
        title = "Second"
        repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf("present First"), uiKit.events)

        uiKit.show(uiKit.alerts.single())
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf("present First", "shown First", "dismiss First", "present Second"), uiKit.events)
        uiKit.show(uiKit.alerts.last())
        uiKit.alerts.forEach { it.confirm() }
        assertEquals(listOf("confirm Second"), received)
    }

    @Test
    fun aChangedAlertOutlastsAPredecessorThatIsSlowToLeave() = assertOutlastsASlowDismissal(sameCaller = true)

    @Test
    fun anAlertOutlastsAnotherCallersAlertThatIsSlowToLeave() = assertOutlastsASlowDismissal(sameCaller = false)

    private fun assertOutlastsASlowDismissal(sameCaller: Boolean) {
        // The first alert is let go once it has shown, or while UIKit is still showing it.
        for (letGoOnceShown in listOf(true, false)) runComposeUiTest {
            val uiKit = HeldAlertUIKit(attachedWhileShowing = true, holdsDismissals = true)
            var title by mutableStateOf("First")
            val received = mutableListOf<String>()
            mainClock.autoAdvance = false
            setContent { key(if (sameCaller) Unit else title) { HeldAlert(title, uiKit, received) } }
            mainClock.advanceTimeByFrame()
            if (letGoOnceShown) uiKit.show(uiKit.alerts.single())
            title = "Second"
            repeat(3) { mainClock.advanceTimeByFrame() }
            if (!letGoOnceShown) uiKit.show(uiKit.alerts.single())
            repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }
            assertEquals(emptyList(), received, "An alert that is waiting its turn is not a dismissed one")
            assertEquals(listOf("present First", "shown First", "dismiss First"), uiKit.events)

            uiKit.finishDismissal()
            repeat(3) { mainClock.advanceTimeByFrame() }
            assertEquals(listOf("present First", "shown First", "dismiss First", "present Second"), uiKit.events)
            uiKit.show(uiKit.alerts.last())
            uiKit.alerts.forEach { it.confirm() }
            assertEquals(listOf("confirm Second"), received)
        }
    }

    @Test
    fun aChangedAlertNeedsNoReportThatItsPredecessorHasGone() = runComposeUiTest {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true, holdsDismissalReports = true)
        var title by mutableStateOf("First")
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent { HeldAlert(title, uiKit, received) }
        mainClock.advanceTimeByFrame()
        uiKit.show(uiKit.alerts.single())
        title = "Second"
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf("present First", "shown First", "dismiss First", "present Second"), uiKit.events)

        uiKit.show(uiKit.alerts.last())
        uiKit.reportDismissal()
        repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }
        assertEquals(emptyList(), received)
        uiKit.alerts.forEach { it.confirm() }
        assertEquals(listOf("confirm Second"), received)
        assertEquals("shown Second", uiKit.events.last(), "A late report must not touch the alert on screen")
    }

    @Test
    fun anAlertOutlastsAnotherCallersSlowAlert() = assertWaitsForAnotherCaller { presenter() }

    @Test
    fun anAlertFromAChildControllerOutlastsASlowAlertOfItsParent() = assertWaitsForAnotherCaller { childPresenter() }

    private fun assertWaitsForAnotherCaller(second: HeldAlertUIKit.() -> IosAlertPresenter) = runComposeUiTest {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        var caller by mutableStateOf("First")
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            key(caller) {
                HeldAlert(caller, uiKit, received) { if (caller == "First") uiKit.presenter() else uiKit.second() }
            }
        }
        mainClock.advanceTimeByFrame()
        caller = "Second"
        repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }
        assertEquals(emptyList(), received, "An alert that is waiting its turn is not a dismissed one")
        assertEquals(listOf("present First"), uiKit.events)

        uiKit.show(uiKit.alerts.single())
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf("present First", "shown First", "dismiss First", "present Second"), uiKit.events)
        uiKit.show(uiKit.alerts.last())
        uiKit.alerts.forEach { it.confirm() }
        assertEquals(listOf("confirm Second"), received)
    }

    @Test
    fun anAlertRemovedWhileItWaitsForAnotherIsNeverPresented() = runComposeUiTest {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        var caller by mutableStateOf<String?>("First")
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent { caller?.let { key(it) { HeldAlert(it, uiKit, received) } } }
        mainClock.advanceTimeByFrame()
        caller = "Second"
        repeat(3) { mainClock.advanceTimeByFrame() }
        caller = null
        repeat(3) { mainClock.advanceTimeByFrame() }
        uiKit.show(uiKit.alerts.single())
        repeat(SLOW_FRAMES) { mainClock.advanceTimeByFrame() }

        assertEquals(listOf("present First", "shown First", "dismiss First"), uiKit.events)
        assertEquals(emptyList(), received)
    }

    @Test
    fun anAlertUIKitKeepsDecliningIsRetriedAndThenReportedOnce() = runComposeUiTest {
        val uiKit = HeldAlertUIKit(declines = true)
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent { HeldAlert("First", uiKit, received) }
        val presentedAt = mutableListOf<Int>()
        var reportedAt: Int? = null
        repeat(SLOW_FRAMES) { frame ->
            if (uiKit.events.size > presentedAt.size) presentedAt += frame
            if (received.isNotEmpty() && reportedAt == null) reportedAt = frame
            mainClock.advanceTimeByFrame()
        }

        val first = presentedAt.first()
        assertEquals(listOf(0, 61), presentedAt.map { it - first }, "Each attempt has 60 grace frames")
        assertEquals(120, reportedAt?.minus(first), "There are 120 retry frames in all")
        assertEquals(listOf("present First", "present First"), uiKit.events)
        assertEquals(listOf("request First"), received)
    }

    @Composable
    private fun HeldAlert(
        title: String,
        uiKit: HeldAlertUIKit,
        received: MutableList<String>,
        presenter: () -> IosAlertPresenter = { uiKit.presenter() },
    ) {
        NativeAlertPresentation(
            title = title,
            text = null,
            confirm = NativeDialogAction("Continue") { received += "confirm $title" },
            additional = null,
            dismiss = null,
            onDismissRequest = { received += "request $title" },
            presenter = remember { presenter() },
        )
    }

    private class AlertFixture {
        val controllers = mutableListOf<UIAlertController>()
        val actions = mutableListOf<Map<String, (UIAlertAction?) -> Unit>>()
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                UIViewController(nibName = null, bundle = null),
                presentedController = { null }, isDismissing = { false }, isAttachedToWindow = { true },
            ),
            controllerFactory = { spec, confirm, additional, dismiss ->
                val handlers = mutableMapOf<String, (UIAlertAction?) -> Unit>()
                makeNativeAlertController(spec, confirm, dismiss, additional) { title, style, handler ->
                    UIAlertAction.actionWithTitle(title, style, handler).also { handlers[title] = handler }
                }.also { controllers += it; actions += handlers }
            },
            presentController = { _, _, completion -> completion() },
            dismissController = { _, completion -> completion() },
        )
    }
}
