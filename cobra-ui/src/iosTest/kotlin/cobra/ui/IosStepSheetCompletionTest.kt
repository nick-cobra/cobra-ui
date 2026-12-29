package cobra.ui

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.autoreleasepool
import kotlinx.coroutines.test.runTest
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UINavigationController
import platform.UIKit.UIViewController
import platform.UIKit.modalInPresentation
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** More frames than either presenter waits before it treats a presentation as declined. */
internal const val SLOW_FRAMES = 200

/** Dismissal completion and disposal. */
@OptIn(
    ExperimentalForeignApi::class,
    BetaInteropApi::class,
    ExperimentalNativeApi::class,
    NativeRuntimeApi::class,
)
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
        assertEquals(UIModalPresentationOverFullScreen, sheet.navigation.modalPresentationStyle)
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

    /** Asks for the sheet from a UIKit that records no presented controller and completes nothing. */
    private fun declined(state: IosStepSheetState = stepState("lists")) = StepSheetFixture(state).also { sheet ->
        sheet.driver.holdPresentations = true
        sheet.presenter.update(sheet.state)
        assertFalse(sheet.presenter.present(), "UIKit has not taken the sheet")
        assertFalse(sheet.presenter.present(), "the attempt is still inside its waiting period")
        assertEquals(1, sheet.driver.presented.size)
    }

    @Test
    fun closingASheetUIKitDeclinedEndsItAtOnceAndItCanBeShownAgain() {
        val sheet = declined()
        val first = sheet.navigation

        sheet.change { copy(presented = false) }

        assertEquals(listOf("dismissed"), sheet.events, "no completion will ever come for a declined sheet")
        assertTrue(sheet.presenter.present(), "nothing is wanted any more")
        assertEquals(1, sheet.driver.presented.size)

        sheet.driver.holdPresentations = false
        sheet.change { copy(presented = true) }
        assertEquals(2, sheet.presentationsNeeded)
        assertTrue(sheet.presenter.present())
        assertEquals(2, sheet.driver.presented.size)
        assertNotEquals(first, sheet.navigation)
        assertEquals(listOf("dismissed"), sheet.events)
        assertEquals(emptyList(), sheet.driver.dismissed)
    }

    private fun aDeclinedSheetIsReplacedOnce(
        from: IosStepSheetState,
        restyle: IosStepSheetState.() -> IosStepSheetState,
    ): StepSheetFixture {
        val sheet = declined(from)
        val first = sheet.navigation

        sheet.change(restyle)
        assertEquals(2, sheet.presentationsNeeded, "the replacement asks to be presented")
        // The late completion of the first attempt stays held; only the replacement completes.
        sheet.driver.holdPresentations = false
        assertTrue(sheet.presenter.present(), "nothing is on screen for the replacement to wait for")
        assertTrue(sheet.presenter.present())

        assertEquals(2, sheet.driver.presented.size)
        assertNotEquals(first, sheet.navigation)
        assertEquals(emptyList(), sheet.driver.dismissed)
        assertEquals(emptyList(), sheet.events)
        return sheet
    }

    private fun replacedByFullScreen() =
        aDeclinedSheetIsReplacedOnce(stepState("lists")) { copy(presentation = NativeStepPresentation.FullScreen) }

    private fun replacedBySheet() =
        aDeclinedSheetIsReplacedOnce(stepState("lists").copy(presentation = NativeStepPresentation.FullScreen)) {
            copy(presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large))
        }

    private fun replacedBySystemMaterial() =
        aDeclinedSheetIsReplacedOnce(stepState("lists")) { copy(background = NativeSheetBackground.SystemMaterial) }

    @Test
    fun aDeclinedSheetSwitchedToFullScreenIsReplacedOnce() {
        assertEquals(UIModalPresentationOverFullScreen, replacedByFullScreen().navigation.modalPresentationStyle)
    }

    @Test
    fun aDeclinedFullScreenSwitchedToASheetIsReplacedOnce() {
        assertNotEquals(UIModalPresentationOverFullScreen, replacedBySheet().navigation.modalPresentationStyle)
    }

    @Test
    fun aDeclinedOpaqueSheetSwitchedToSystemMaterialIsReplacedOnce() {
        assertFalse(replacedBySystemMaterial().navigation.view.opaque)
    }

    @Test
    fun aLateCompletionAfterADeclinedSheetWasClosedOnlyTakesThatSheetAway() {
        val sheet = declined()
        val first = sheet.navigation
        sheet.change { copy(presented = false) }
        assertEquals(listOf("dismissed"), sheet.events)

        assertLateCompletionOnlyDismisses(sheet, first)
    }

    @Test
    fun aLateCompletionAfterTheFlowWasShownAgainLeavesTheNewSheetOpen() {
        val sheet = declined()
        val first = sheet.navigation
        sheet.change { copy(presented = false) }
        sheet.driver.holdPresentations = false
        sheet.change { copy(presented = true) }
        assertTrue(sheet.presenter.present())
        assertEquals(2, sheet.driver.presented.size)

        assertLateCompletionOnlyDismisses(sheet, first)
        sheet.activate(sheet.closeAction)
        assertEquals(listOf("dismissed", "request"), sheet.events, "the new sheet still answers its Close button")
    }

    @Test
    fun aLateCompletionAfterADeclinedSheetWasReplacedOnlyTakesThatSheetAway() {
        listOf(replacedByFullScreen(), replacedBySheet(), replacedBySystemMaterial()).forEach { sheet ->
            assertLateCompletionOnlyDismisses(sheet, sheet.driver.presented.first() as UINavigationController)
            sheet.activate(sheet.closeAction)
            assertEquals(listOf("request"), sheet.events, "the replacement still answers its Close button")
        }
    }

    private fun assertLateCompletionOnlyDismisses(sheet: StepSheetFixture, dropped: UINavigationController) {
        val events = sheet.events.toList()
        val needed = sheet.presentationsNeeded
        val presented = sheet.driver.presented.size

        sheet.driver.completePresentations()
        assertEquals(listOf(dropped), sheet.driver.dismissed.map { it as UINavigationController })
        sheet.driver.completeDismissals().forEach { it() }

        assertTrue(sheet.presenter.present())
        assertEquals(1, sheet.driver.dismissed.size)
        assertEquals(presented, sheet.driver.presented.size)
        assertEquals(needed, sheet.presentationsNeeded)
        assertEquals(events, sheet.events, "a dropped sheet reports nothing")
    }

    @Test
    fun severalChangesWhileUIKitDeclinesPresentOnlyTheLastOne() {
        val sheet = declined()

        sheet.change { copy(presentation = NativeStepPresentation.FullScreen) }
        assertFalse(sheet.presenter.present(), "UIKit declines the replacement too")
        sheet.change { copy(presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large)) }
        sheet.change { copy(background = NativeSheetBackground.SystemMaterial) }
        sheet.change { copy(presented = false) }
        sheet.change { copy(presented = true) }
        sheet.driver.holdPresentations = false
        assertTrue(sheet.presenter.present())

        assertEquals(3, sheet.driver.presented.size)
        assertFalse(sheet.navigation.view.opaque)
        assertEquals(emptyList(), sheet.events)
        val dropped = sheet.driver.presented.take(2)
        sheet.driver.completePresentations()
        sheet.driver.completeDismissals()
        assertEquals(dropped, sheet.driver.dismissed)
        assertEquals(emptyList(), sheet.events)
        assertTrue(sheet.closeItem.enabled)
    }

    @Test
    fun restylingThenClosingADeclinedSheetReportsOneDismissal() {
        val sheet = declined()

        sheet.change { copy(presentation = NativeStepPresentation.FullScreen) }
        sheet.change { copy(presented = false) }
        assertTrue(sheet.presenter.present())
        assertTrue(sheet.presenter.present())

        assertEquals(1, sheet.driver.presented.size)
        assertEquals(listOf("dismissed"), sheet.events)
    }

    @Test
    fun aReplacementIsNotStackedOnADroppedSheetThatUIKitTookLate() {
        val sheet = declined()
        val first = sheet.navigation
        sheet.change { copy(presentation = NativeStepPresentation.FullScreen) }

        sheet.hostTakesPresentations = true
        assertFalse(sheet.presenter.present())
        assertEquals(1, sheet.driver.presented.size, "dismissing the late sheet would take a sheet above it away")
        sheet.presenter.presentationGaveUp()
        assertEquals(emptyList(), sheet.events, "waiting for the late sheet is not a refusal by the host")
        sheet.driver.completePresentations()
        assertEquals(listOf(first), sheet.driver.dismissed.map { it as UINavigationController })
        sheet.hostTakesPresentations = false
        sheet.driver.holdPresentations = false
        val needed = sheet.presentationsNeeded
        sheet.driver.completeDismissals().forEach { it() }

        assertEquals(needed + 1, sheet.presentationsNeeded, "the replacement gets a fresh retry budget")
        assertTrue(sheet.presenter.present())
        assertEquals(2, sheet.driver.presented.size)
        assertEquals(1, sheet.driver.dismissed.size)
        assertEquals(emptyList(), sheet.events)
    }

    /** [taken] has just been taken late: nothing may be presented until UIKit has taken it away again. */
    private fun assertWaitsForTheLateSheet(sheet: StepSheetFixture, taken: UIViewController) {
        val presented = sheet.driver.presented.size
        val dismissed = sheet.driver.dismissed.toList()
        sheet.takenLate = taken
        val accepted = sheet.presenter.present()
        assertEquals(presented, sheet.driver.presented.size, "dismissing the late sheet would take a sheet above it away")
        assertFalse(accepted)
        sheet.driver.completePresentations()
        assertEquals(dismissed + taken, sheet.driver.dismissed)

        sheet.takenLate = null
        sheet.driver.holdPresentations = false
        sheet.driver.completeDismissals()
        assertTrue(sheet.presenter.present())
        assertEquals(presented + 1, sheet.driver.presented.size)
        assertEquals(dismissed + taken, sheet.driver.dismissed)
        assertTrue(sheet.closeItem.enabled)
    }

    @Test
    fun aDroppedSheetIsStillWatchedForAfterAReplacementAppeared() {
        val sheet = replacedByFullScreen()
        val (first, second) = sheet.driver.presented
        collectGarbage()

        sheet.change { copy(presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large)) }
        sheet.driver.completeDismissals()
        assertEquals(listOf(second), sheet.driver.dismissed)

        assertWaitsForTheLateSheet(sheet, first)
        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun aRetryIsNotStackedOnAnAttemptUIKitTookAfterItsWaitingPeriod() {
        val sheet = declined()
        // An unavailable host keeps the retry back while the waiting period runs out.
        sheet.hostReady = false
        repeat(SLOW_FRAMES) { assertFalse(sheet.presenter.present()) }
        sheet.hostReady = true

        assertWaitsForTheLateSheet(sheet, sheet.navigation)
        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun aFlowShownAfterGivingUpIsNotStackedOnAnAttemptUIKitTookLate() {
        val sheet = declined()
        sheet.presenter.presentationGaveUp()
        sheet.change { copy(presented = false) }
        sheet.change { copy(presented = true) }

        assertWaitsForTheLateSheet(sheet, sheet.navigation)
        assertEquals(listOf("request", "dismissed"), sheet.events)
    }

    @Test
    fun declinedSheetsUIKitLetGoOfAreFreed() {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        val controllers = List(3) { declineThenClose(sheet) }

        assertTrue(becomesTrue { controllers.all { it.get() == null } }, "the presenter still holds a declined sheet")

        sheet.driver.holdPresentations = false
        sheet.change { copy(presented = true) }
        assertTrue(sheet.presenter.present())
        assertEquals(List(3) { "dismissed" }, sheet.events)
    }

    private fun declineThenClose(sheet: StepSheetFixture): WeakReference<UIViewController> = autoreleasepool {
        sheet.change { copy(presented = true) }
        assertFalse(sheet.presenter.present())
        val declined = WeakReference(sheet.driver.presented.single())
        sheet.change { copy(presented = false) }
        sheet.driver.forgetPresentations()
        sheet.built.clear()
        declined
    }

    private fun becomesTrue(condition: () -> Boolean): Boolean {
        repeat(40) {
            collectGarbage()
            if (autoreleasepool { condition() }) return true
        }
        return false
    }

    /** UIKit objects are released on the main run loop, after the collection that found them unused. */
    private fun collectGarbage() {
        GC.collect()
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
    }

    @Test
    fun closingASheetUIKitTookWaitsForItsCompletionAndReportsOnce() {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.hostTakesPresentations = true
        sheet.presentationsOnScreen = false
        sheet.presenter.update(sheet.state)
        assertTrue(sheet.presenter.present())

        sheet.change { copy(presented = false) }
        assertEquals(emptyList(), sheet.driver.dismissed, "UIKit is still showing the sheet")
        assertEquals(emptyList(), sheet.events)
        sheet.driver.completePresentations()
        assertEquals(listOf(sheet.navigation), sheet.driver.dismissed.map { it as UINavigationController })
        assertEquals(emptyList(), sheet.events, "the dismissal has not ended")
        sheet.driver.completeDismissals().forEach { it() }

        assertEquals(listOf("dismissed"), sheet.events)
    }

    /** [sheet] was given up before it appeared. A second caller of the same screen waits until it has left. */
    private fun assertNothingGoesOver(sheet: StepSheetFixture, givenUp: UIViewController) {
        val other = sheet.presentationHost()
        assertNull(other.topMostPresentableController(), "it would leave with the sheet below it")
        sheet.driver.completePresentations()
        assertNull(other.topMostPresentableController())
        assertEquals(listOf(givenUp), sheet.driver.dismissed)

        sheet.hostTakesPresentations = false
        sheet.takenLate = null
        sheet.driver.completeDismissals()
        assertEquals(sheet.host, other.topMostPresentableController())
        assertFalse(leavingControllers.containsObject(givenUp))
    }

    @Test
    fun nothingGoesOverASheetGivenUpWhileUIKitShowsIt() = assertEach<StepSheetFixture.() -> Unit>(
        "removed" to { presenter.dispose() },
        "closed" to { change { copy(presented = false) } },
        "changed to full screen" to { change { copy(presentation = NativeStepPresentation.FullScreen) } },
        "changed background" to { change { copy(background = NativeSheetBackground.SystemMaterial) } },
    ) { giveUp ->
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.hostTakesPresentations = true
        sheet.presenter.update(sheet.state)
        assertTrue(sheet.presenter.present())
        assertEquals<UIViewController?>(sheet.navigation, sheet.presentationHost().topMostPresentableController())

        sheet.giveUp()

        assertNothingGoesOver(sheet, sheet.navigation)
    }

    @Test
    fun nothingGoesOverAGivenUpAttemptThatUIKitTookLate() {
        val sheet = declined()
        val attempt = sheet.navigation
        sheet.change { copy(presented = false) }
        assertEquals(sheet.host, sheet.presentationHost().topMostPresentableController(), "UIKit has not taken it")

        sheet.takenLate = attempt

        assertNothingGoesOver(sheet, attempt)
        assertEquals(listOf("dismissed"), sheet.events)
    }

    @Test
    fun restylingASheetUIKitTookWaitsForItToLeave() {
        val sheet = StepSheetFixture()
        sheet.driver.holdPresentations = true
        sheet.hostTakesPresentations = true
        sheet.presentationsOnScreen = false
        sheet.presenter.update(sheet.state)
        assertTrue(sheet.presenter.present())
        val first = sheet.navigation

        sheet.change { copy(presentation = NativeStepPresentation.FullScreen) }
        assertFalse(sheet.presenter.present())
        assertEquals(emptyList(), sheet.driver.dismissed)
        sheet.driver.completePresentations()
        assertEquals(listOf(first), sheet.driver.dismissed.map { it as UINavigationController })
        assertFalse(sheet.presenter.present())
        assertEquals(1, sheet.driver.presented.size)
        sheet.hostTakesPresentations = false
        sheet.driver.holdPresentations = false
        sheet.driver.completeDismissals()

        assertTrue(sheet.presenter.present())
        assertEquals(2, sheet.driver.presented.size)
        assertEquals(emptyList(), sheet.events)
    }
}
