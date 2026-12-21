package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.test.runTest
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UINavigationController
import platform.UIKit.modalInPresentation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** More frames than either presenter waits before it treats a presentation as declined. */
internal const val SLOW_FRAMES = 200

/** Dismissal completion and disposal. */
@OptIn(ExperimentalForeignApi::class)
class IosStepSheetCompletionTest {
    @Test
    fun onDismissedWaitsForUIKitsCompletionAndRunsExactlyOnce() {
        val sheet = StepSheetFixture(stepState("lists", "items"))
        sheet.show()
        val navigation = sheet.navigation

        sheet.change { copy(presented = false) }

        assertEquals(listOf(navigation), sheet.driver.dismissed.map { it })
        assertEquals(0, sheet.count("dismissed"), "nothing has left the screen while UIKit holds its completion")
        assertFalse(sheet.closeItem.enabled)
        sheet.activate(sheet.closeAction)
        sheet.activate(sheet.backActionOf(sheet.top))
        assertEquals(emptyList(), sheet.events)

        val completions = sheet.driver.completeDismissals()
        completions.forEach { it() }

        assertEquals(listOf("dismissed"), sheet.events)
    }

    @Test
    fun aDisposedPresentationNeverReportsItsCompletion() {
        val sheet = StepSheetFixture()
        sheet.show()
        sheet.change { copy(presented = false) }

        sheet.presenter.dispose()
        sheet.driver.completeDismissals()

        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun aSupersededPresentationNeverReportsItsCompletion() {
        val sheet = StepSheetFixture()
        sheet.show()
        val first = sheet.navigation

        sheet.change { copy(presentation = NativeStepPresentation.FullScreen) }

        assertEquals(listOf(first), sheet.driver.dismissed.map { it as UINavigationController })
        assertEquals(2, sheet.presentationsNeeded, "the replacement asks to be presented")
        assertFalse(sheet.presenter.present(), "the replacement waits until the superseded sheet has left")
        sheet.driver.completeDismissals()
        assertTrue(sheet.presenter.present())
        assertNotEquals(first, sheet.navigation)
        assertEquals(UIModalPresentationFullScreen, sheet.navigation.modalPresentationStyle)
        sheet.systemDidDismiss(first)
        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun anInteractiveDismissalAsksThenCompletesOnceEach() {
        val sheet = StepSheetFixture()
        sheet.show()
        val navigation = sheet.navigation
        sheet.answer = NativeDismissResult.Refused

        sheet.systemDidDismiss(navigation)
        sheet.systemDidDismiss(navigation)
        sheet.change { copy(presented = false) }

        assertEquals(listOf("request", "dismissed"), sheet.events, "the answer to a finished swipe is ignored")
        assertEquals(1, sheet.driver.presented.size, "an unchanged request must not reopen a swiped sheet")
        assertEquals(emptyList(), sheet.driver.dismissed)
    }

    @Test
    fun aSwipeAfterAnAcceptedCloseDoesNotAskAgain() {
        val sheet = StepSheetFixture()
        sheet.show()

        sheet.activate(sheet.closeAction)
        sheet.systemDidDismiss()

        assertEquals(listOf("request", "dismissed"), sheet.events)
    }

    @Test
    fun presentingAgainDuringADismissalWaitsForItAndStartsAFreshLatch() {
        val sheet = StepSheetFixture()
        sheet.show()
        val first = sheet.navigation
        sheet.activate(sheet.closeAction)
        sheet.change { copy(presented = false) }
        val needed = sheet.presentationsNeeded

        sheet.change { copy(presented = true) }

        assertEquals(needed, sheet.presentationsNeeded, "the new presentation waits for the old one")
        assertTrue(sheet.presenter.present())
        assertEquals(1, sheet.driver.presented.size)
        sheet.driver.completeDismissals()
        assertEquals(1, sheet.count("dismissed"))
        assertEquals(needed + 1, sheet.presentationsNeeded)
        assertTrue(sheet.presenter.present())
        assertNotEquals(first, sheet.navigation)
        assertTrue(sheet.closeItem.enabled, "a new presentation has a fresh Close latch")
        assertEquals(1, sheet.count("dismissed"))
    }

    @Test
    fun aDismissalAskedForWhileTheSheetIsStillAppearingWaitsForIt() {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.presenter.update(sheet.state)
        assertFalse(sheet.presenter.present(), "held presentation must wait for acceptance")

        sheet.change { copy(presented = false) }
        assertEquals(emptyList(), sheet.driver.dismissed)
        sheet.driver.completePresentations()
        assertEquals(1, sheet.driver.dismissed.size)
        sheet.driver.completeDismissals()

        assertEquals(listOf("dismissed"), sheet.events)
    }

    @Test
    fun switchingBetweenOpaqueAndSystemMaterialSupersedesTheSheet() {
        val sheet = StepSheetFixture()
        sheet.show()
        val first = sheet.navigation

        sheet.change { copy(background = NativeSheetBackground.SystemMaterial) }

        assertEquals(listOf(first), sheet.driver.dismissed.map { it as UINavigationController })
        assertFalse(sheet.presenter.present())
        sheet.driver.completeDismissals()
        assertTrue(sheet.presenter.present())
        assertNotEquals(first, sheet.navigation)
        assertFalse(sheet.navigation.view.opaque)
    }

    @Test
    fun fullScreenAlwaysStaysOpaqueEvenWithSystemMaterialRequested() {
        val sheet = StepSheetFixture(
            stepState("lists").copy(
                presentation = NativeStepPresentation.FullScreen,
                background = NativeSheetBackground.SystemMaterial,
            ),
        )
        sheet.show()
        assertTrue(sheet.navigation.view.opaque)
    }

    @Test
    fun aRequestWithdrawnBeforeTheHostCouldPresentStillCompletesOnce() {
        val sheet = StepSheetFixture()
        sheet.hostReady = false
        sheet.presenter.update(sheet.state)
        assertFalse(sheet.presenter.present())

        sheet.change { copy(presented = false) }
        sheet.hostReady = true

        assertTrue(sheet.presenter.present())
        assertEquals(0, sheet.driver.presented.size)
        assertEquals(listOf("dismissed"), sheet.events)
    }

    @Test
    fun aSheetThatWasNeverAskedForReportsNothing() {
        val sheet = StepSheetFixture(stepState("lists").copy(presented = false))

        sheet.presenter.update(sheet.state)

        assertEquals(0, sheet.presentationsNeeded)
        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun aSlowSheetThatUIKitTookIsNeitherRepeatedNorReplaced() {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.hostTakesPresentations = true
        sheet.presentationsOnScreen = false
        sheet.presenter.update(sheet.state)

        repeat(SLOW_FRAMES) { sheet.presenter.present() }
        sheet.presentationsOnScreen = true
        sheet.presenter.present()
        sheet.driver.completePresentations()

        assertTrue(sheet.presenter.present())
        assertEquals(1, sheet.driver.presented.size)
        assertEquals(emptyList(), sheet.driver.dismissed)
        sheet.activate(sheet.closeAction)
        assertEquals(listOf("request"), sheet.events, "the sheet on screen still answers its Close button")
    }

    @Test
    fun aSheetUIKitKeepsRefusingIsRetriedAndThenEndsTheFlowOnce() = runTest {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.presenter.update(sheet.state)

        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 120),
            present = sheet.presenter::present,
            awaitFrame = {},
            onGaveUp = sheet.presenter::presentationGaveUp,
        )

        assertEquals(2, sheet.driver.presented.size, "a refused sheet is asked for again")
        assertEquals(listOf("request", "dismissed"), sheet.events)
    }

    @Test
    fun aSheetTakenOnTheLastAllowedFrameDoesNotEndTheFlow() = runTest {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.hostTakesPresentations = true
        sheet.presentationsOnScreen = false
        sheet.hostReady = false
        sheet.presenter.update(sheet.state)
        var frames = 0

        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 10),
            present = sheet.presenter::present,
            awaitFrame = { if (++frames == 10) sheet.hostReady = true },
            onGaveUp = sheet.presenter::presentationGaveUp,
        )
        sheet.presentationsOnScreen = true
        sheet.driver.completePresentations()

        assertEquals(1, sheet.driver.presented.size)
        assertEquals(emptyList(), sheet.driver.dismissed)
        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun anExhaustedPresentationRetryEndsTheFlowOnce() {
        val sheet = StepSheetFixture()
        sheet.hostReady = false
        sheet.presenter.update(sheet.state)

        sheet.presenter.presentationGaveUp()
        sheet.presenter.presentationGaveUp()

        assertEquals(listOf("request", "dismissed"), sheet.events)
    }

    @Test
    fun removalDismissesTheSheetAndLaterUIKitCallbacksNotifyNobody() {
        val sheet = StepSheetFixture(stepState("lists", "items").copy(confirmBeforeDismiss = true))
        sheet.show()
        val navigation = sheet.navigation
        val close = sheet.closeAction
        val back = sheet.backActionOf(sheet.top)

        sheet.presenter.dispose()
        sheet.presenter.dispose()

        assertEquals(listOf(navigation), sheet.driver.dismissed.map { it as UINavigationController })
        assertFalse(navigation.modalInPresentation, "a retired sheet must never trap the user")
        sheet.activate(close)
        sheet.activate(back)
        sheet.systemDidAttemptToDismiss(navigation)
        navigation.popViewControllerAnimated(false)
        sheet.didShow(navigation)
        sheet.systemDidDismiss(navigation)
        sheet.driver.completeDismissals()
        sheet.presenter.settlePop()
        sheet.presenter.update(sheet.state)

        assertEquals(emptyList(), sheet.events)
        assertEquals(1, sheet.driver.presented.size)
    }

    @Test
    fun removalWhileTheSheetIsStillAppearingTakesItDownWhenItArrives() {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.presenter.update(sheet.state)
        assertFalse(sheet.presenter.present(), "held presentation must wait for acceptance")

        sheet.presenter.dispose()
        sheet.driver.completePresentations()

        assertEquals(1, sheet.driver.dismissed.size)
        sheet.driver.completeDismissals()
        assertEquals(emptyList(), sheet.events)
    }
}
