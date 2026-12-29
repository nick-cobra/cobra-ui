package cobra.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIControlEventPrimaryActionTriggered
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.addChildViewController
import platform.UIKit.modalInPresentation
import platform.UIKit.navigationController
import platform.UIKit.navigationItem
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * What a presenter does when its alert or sheet leaves with one below it. The sample's StackedDismissalTests
 * have UIKit itself present and dismiss the alerts, which needs an app.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class IosStackedDismissalTest {
    /** Other tests ask presenters without a window for a turn and never dispose them. Nothing waits for those. */
    private val waitingBefore = waitingHosts.toList()
    private val sheet = SheetFixture()
    private val flow = StepSheetFixture(stepState("lists", "items")).apply { hostTakesPresentations = true }

    /** Run after each test, also one that failed half-way. */
    private val cleanups = mutableListOf<() -> Unit>()

    private val links = mutableListOf<Link>()

    /** Holds the next dismissals of [link] until the test runs them, or ends. */
    private fun hold(link: Link): MutableList<() -> Unit> {
        val held = mutableListOf<() -> Unit>()
        link.held = held
        cleanups.add(0) {
            link.held = null
            held.toList().forEach { it() }
        }
        return held
    }

    /** While this is set, UIKit is slow to detach what was over a controller that has gone, until the test says so. */
    private var heldDetachments: MutableList<() -> Unit>? = null
    private var dismissals = 0

    private fun holdDetachments(): MutableList<() -> Unit> {
        val held = mutableListOf<() -> Unit>()
        heldDetachments = held
        cleanups.add(0) {
            heldDetachments = null
            held.toList().forEach { it() }
        }
        return held
    }

    @AfterTest
    fun nothingStaysRegistered() {
        // A dismissal waits, and asks again, for as long as one of them arrives. Also one that is in no chain now.
        links.forEach { it.arriving = false }
        cleanups.forEach { it() }
        // Before the look at what still waits, because this can begin a dismissal as well.
        sheet.presenter.dispose()
        flow.presenter.dispose()
        flow.driver.completeDismissals()
        // One that still looks again on the next frame ends here, not in the next test.
        if (links.isNotEmpty() || detachments.isNotEmpty()) runMainLoop()
        val detaching = detachments.toList()
        endWhatStillWaits()
        val unfinished = detachments.toList()
        val waiting = waitingHosts.toList()
        // Whatever this test left behind, the next one starts without it.
        waitingHosts.clear()
        waitingHosts.addAll(waitingBefore)
        detachments.clear()
        assertEquals(waitingBefore, waiting, "one left behind would hold up every later alert and sheet")
        assertEquals(emptyList(), detaching)
        assertEquals(emptyList(), unfinished, "it would look again in the next test")
        assertFalse(sheetPresenters.containsObject(sheet.presenter))
        assertFalse(sheetPresenters.containsObject(flow.presenter))
        (sheet.built + flow.driver.presented).forEach {
            assertNull(it.parentViewController)
            assertFalse(leavingControllers.containsObject(it))
        }
    }

    /** After a failure UIKit can still seem to attach one to another. What waits for that would go on in the next test. */
    private fun endWhatStillWaits() {
        if (links.isEmpty() && detachments.isEmpty()) return
        links.forEach { it.letGo() }
        detachments.forEach { it.framesLeft = 0 }
        runMainLoop()
        links.clear()
    }

    /** A sheet over a real controller, with the chain of presented controllers in the hands of the test. */
    private class SheetFixture(dismissButtonTitle: String? = null) {
        val root = UIViewController(nibName = null, bundle = null)
        val built = mutableListOf<UIViewController>()
        var onScreen: UIViewController? = null
        var dismissing: UIViewController? = null
        var requests = 0
        var closed = 0
        var refuses = false
        val presenter = IosSheetPresenter(
            host = root,
            onDismissedByUser = { closed++ },
            controllerFactory = { UIViewController(nibName = null, bundle = null).also { built += it } },
            dismissButtonTitle = dismissButtonTitle,
            presentationHost = IosPresentationHost(
                root = root,
                presentedController = { if (it === root) onScreen else null },
                isDismissing = { it === dismissing },
                isAttachedToWindow = { true },
            ),
            presentController = { _, controller, onPresented ->
                requests++
                if (!refuses) {
                    onScreen = controller
                    onPresented()
                }
            },
        )

        /** Opens the sheet and takes it away with the one below it. */
        fun lose() {
            assertTrue(presenter.present(NativeSheetDetent.Large))
            leave()
        }

        fun leave() {
            val gone = assertNotNull(presenter.leftWith(listOfNotNull(onScreen)))
            assertFalse(presenter.present(NativeSheetDetent.Large), "it is still leaving")
            assertEquals(0, presenter.timesLost, "nothing is asked for while UIKit still animates")
            onScreen = null
            gone()
        }
    }

    private fun loseFlow() {
        flow.show()
        val gone = assertNotNull(flow.presenter.leftWith(listOf(flow.navigation)))
        assertFalse(flow.presenter.present(), "it is still leaving")
        assertEquals(1, flow.presentationsNeeded, "nothing is asked for while UIKit still animates")
        flow.hostTakesPresentations = false
        gone()
    }

    @Test
    fun aSheetThatLeftWithAnotherReturnsAsTheSameController() {
        sheet.lose()
        assertEquals(sheet.root, sheet.built.single().parentViewController, "Compose must see it as still in use")
        sheet.presenter.setGuarded(true)

        assertTrue(sheet.presenter.present(NativeSheetDetent.Medium))
        assertNull(sheet.built.single().parentViewController)
        assertTrue(sheet.built.single().modalInPresentation)
        assertEquals(listOf(1, 2, 1, 0), listOf(sheet.built.size, sheet.requests, sheet.presenter.timesLost, sheet.closed))
    }

    @Test
    fun aSheetClosedWhileItIsAwayDoesNotReturn() {
        sheet.lose()
        sheet.presenter.dispose()
        assertNull(sheet.built.single().parentViewController)
        assertEquals(0, sheet.closed)
    }

    @Test
    fun aSheetClosedWhileItIsLeavingWithAnotherIsNotKept() {
        sheet.presenter.present(NativeSheetDetent.Large)
        val gone = assertNotNull(sheet.presenter.leftWith(sheet.built.toList()))
        sheet.presenter.dispose()
        gone()
        assertNull(sheet.built.single().parentViewController)
        assertEquals(0, sheet.closed)
    }

    @Test
    fun aSheetThatCannotReturnIsReportedAsClosedOnce() {
        sheet.lose()
        sheet.presenter.presentationGaveUp()
        assertNull(sheet.built.single().parentViewController)
        assertEquals(1, sheet.closed)
    }

    /** The caller did not accept Close, for example to ask about changes. It must still hear that the sheet has gone. */
    @Test
    fun aSheetThatItsCallerKeptAfterCloseReportsThatItCannotReturn() {
        val sheet = SheetFixture(dismissButtonTitle = "Close").also { cleanups += it.presenter::dispose }
        assertTrue(sheet.presenter.present(NativeSheetDetent.Large))
        val close = assertNotNull(sheet.built.single().navigationItem.leftBarButtonItem?.primaryAction)
        UIButton.buttonWithType(UIButtonTypeSystem).run {
            addAction(close, forControlEvents = UIControlEventPrimaryActionTriggered)
            sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
        }
        assertEquals(1, sheet.closed)
        sheet.leave()
        sheet.presenter.presentationGaveUp()
        assertNull(sheet.built.single().navigationController?.parentViewController)
        assertEquals(2, sheet.closed)
    }

    @Test
    fun aStepSheetWhoseCloseWasAcceptedDoesNotAskAgainWhenItCannotReturn() {
        flow.show()
        flow.activate(flow.closeAction)
        assertEquals(listOf("request"), flow.events)
        assertNotNull(flow.presenter.leftWith(listOf(flow.navigation)))
        flow.presenter.presentationGaveUp(isFinal = true)
        assertEquals(listOf("request", "dismissed"), flow.events)
    }

    /** Compose looks for the window of its page twice a second, so a refused sheet is kept again at once. */
    @Test
    fun aSheetThatUIKitRefusesToReturnIsKeptForTheNextAttempt() {
        sheet.lose()
        sheet.refuses = true
        repeat(100) {
            assertFalse(sheet.presenter.present(NativeSheetDetent.Large))
            assertEquals(sheet.root, sheet.built.single().parentViewController)
        }
        sheet.refuses = false
        assertTrue(sheet.presenter.present(NativeSheetDetent.Large))
        assertEquals(sheet.built.single(), sheet.onScreen, "the same sheet, with what its page remembers")
        assertNull(sheet.onScreen?.parentViewController)
        assertEquals(0, sheet.closed)
    }

    @Test
    fun aStepSheetThatUIKitRefusesToReturnIsKeptForTheNextAttempt() {
        loseFlow()
        val first = flow.navigation
        flow.driver.holdPresentations = true
        repeat(100) {
            assertFalse(flow.presenter.present())
            assertEquals(flow.host, first.parentViewController)
        }
        flow.driver.holdPresentations = false
        assertTrue(flow.presenter.present())
        assertEquals(1, flow.driver.presented.distinct().size)
        assertNull(first.parentViewController)
        assertEquals(emptyList(), flow.events)
    }

    /** While something is still animating there, UIKit's answer can come late, and Compose would look meanwhile. */
    @Test
    fun aSheetStaysAttachedUntilTheTransitionWhereItReturnsHasEnded() {
        sheet.lose()
        val first = sheet.built.single()
        sheet.refuses = true
        var inTransition = true
        sheet.presenter.presentationHost.isInTransition = { inTransition }
        repeat(100) {
            assertFalse(sheet.presenter.present(NativeSheetDetent.Large))
            assertEquals(sheet.root, first.parentViewController)
        }
        assertEquals(1, sheet.requests, "UIKit is not asked meanwhile")

        inTransition = false
        assertFalse(sheet.presenter.present(NativeSheetDetent.Large))
        assertEquals(sheet.root, first.parentViewController, "a refusal keeps it at once")
        sheet.refuses = false
        assertTrue(sheet.presenter.present(NativeSheetDetent.Large))
        assertEquals(first, sheet.onScreen)
        assertEquals(0, sheet.closed)
    }

    @Test
    fun aStepSheetStaysAttachedUntilTheTransitionWhereItReturnsHasEnded() {
        loseFlow()
        val first = flow.navigation
        flow.driver.holdPresentations = true
        var inTransition = true
        flow.presenter.presentationHost.isInTransition = { inTransition }
        repeat(100) {
            assertFalse(flow.presenter.present())
            assertEquals(flow.host, first.parentViewController)
        }
        assertEquals(1, flow.driver.presented.size, "UIKit is not asked meanwhile")

        inTransition = false
        assertFalse(flow.presenter.present())
        assertEquals(flow.host, first.parentViewController, "a refusal keeps it at once")
        flow.driver.holdPresentations = false
        assertTrue(flow.presenter.present())
        assertEquals(1, flow.driver.presented.distinct().size)
        assertEquals(emptyList(), flow.events)
    }

    /** A long transition is not a refusal, so it does not use up the retries. */
    @Test
    fun waitingForATransitionUsesNoRetry() = runComposeUiTest {
        sheet.lose()
        var inTransition = true
        val host = sheet.presenter.presentationHost
        host.isInTransition = { inTransition }
        assertFalse(sheet.presenter.present(NativeSheetDetent.Large))
        mainClock.autoAdvance = false
        var waited = 0
        setContent { LaunchedEffect(Unit) { host.awaitRetryFrame(); waited++ } }
        repeat(300) { mainClock.advanceTimeByFrame() }
        assertEquals(0, waited)
        inTransition = false
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(1, waited)
    }

    /** Also one that starts after UIKit has refused the sheet, such as on the frame before the last retry. */
    @Test
    fun aTransitionThatStartsAfterARefusalUsesNoRetryEither() {
        sheet.lose()
        sheet.refuses = true
        assertFalse(sheet.presenter.present(NativeSheetDetent.Large))
        assertWaitsForATransition(sheet.presenter.presentationHost)
    }

    @Test
    fun aTransitionThatStartsAfterARefusedStepSheetUsesNoRetryEither() {
        loseFlow()
        flow.driver.holdPresentations = true
        assertFalse(flow.presenter.present())
        assertWaitsForATransition(flow.presenter.presentationHost)
    }

    /** Runs the presenter's own retry loop so the last remaining retry survives a transition started after refusals. */
    @Test
    fun aReturningSheetKeepsItsLastRetryAcrossATransition() = runComposeUiTest {
        sheet.lose()
        val first = sheet.built.single()
        sheet.refuses = true
        var inTransition = false
        sheet.presenter.presentationHost.isInTransition = { inTransition }
        mainClock.autoAdvance = false
        setContent { Ask(sheet.presenter, retryBudget = 2) }
        // Advance until the first 2 refused attempts have been made (1 initial + 2 refused = 3 requests),
        // leaving 1 final allowed attempt in SheetPresentationDriver(retryBudget = 2).
        repeat(10) { if (sheet.requests < 3) mainClock.advanceTimeByFrame() }
        assertEquals(3, sheet.requests)
        assertEquals(0, sheet.closed)
        assertEquals(sheet.root, first.parentViewController)

        inTransition = true
        repeat(300) { mainClock.advanceTimeByFrame() }
        assertEquals(3, sheet.requests, "UIKit is not asked while the transition runs")
        assertEquals(0, sheet.closed, "the caller does not hear that the sheet closed during the transition")
        assertEquals(sheet.root, first.parentViewController)

        inTransition = false
        sheet.refuses = false
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertEquals(4, sheet.requests, "UIKit is asked once after the transition ends")
        assertSame(first, sheet.onScreen)
        assertNull(first.parentViewController)
        assertEquals(0, sheet.closed)
    }

    @Test
    fun aReturningStepSheetKeepsItsLastRetryAcrossATransition() = runComposeUiTest {
        loseFlow()
        val first = flow.navigation
        flow.driver.holdPresentations = true
        var inTransition = false
        flow.presenter.presentationHost.isInTransition = { inTransition }
        mainClock.autoAdvance = false
        setContent {
            LaunchedEffect(flow.presenter) {
                presentWithRetry(
                    driver = SheetPresentationDriver(retryBudget = 2),
                    present = flow.presenter::present,
                    awaitFrame = { flow.presenter.presentationHost.awaitRetryFrame(flow.presenter::isSettled) },
                    onGaveUp = { flow.presenter.presentationGaveUp() },
                )
            }
        }
        // Advance until the first 2 refused attempts have been made (1 initial + 2 refused = 3 presentations),
        // leaving 1 final allowed attempt in SheetPresentationDriver(retryBudget = 2).
        repeat(10) { if (flow.driver.presented.size < 3) mainClock.advanceTimeByFrame() }
        assertEquals(3, flow.driver.presented.size)
        assertEquals(emptyList(), flow.events)
        assertEquals(flow.host, first.parentViewController)

        inTransition = true
        repeat(300) { mainClock.advanceTimeByFrame() }
        assertEquals(3, flow.driver.presented.size, "UIKit is not asked while the transition runs")
        assertEquals(emptyList(), flow.events, "the caller does not hear that the step sheet closed during the transition")
        assertEquals(flow.host, first.parentViewController)

        inTransition = false
        flow.driver.holdPresentations = false
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertEquals(4, flow.driver.presented.size, "UIKit is asked once after the transition ends")
        assertSame(first, flow.driver.presented.last())
        assertEquals(1, flow.driver.presented.distinct().size)
        assertNull(first.parentViewController)
        assertEquals(emptyList(), flow.events)
    }

    private fun assertWaitsForATransition(host: IosPresentationHost) = runComposeUiTest {
        var inTransition = true
        host.isInTransition = { inTransition }
        mainClock.autoAdvance = false
        var waited = 0
        setContent { LaunchedEffect(Unit) { repeat(3) { host.awaitRetryFrame(); waited++ } } }
        repeat(300) { mainClock.advanceTimeByFrame() }
        assertEquals(0, waited, "a transition is not a refusal")
        inTransition = false
        repeat(2) { mainClock.advanceTimeByFrame() }
        assertTrue(waited in 1..2, "the next attempt follows at once: $waited")
        inTransition = true
        val before = waited
        repeat(1_000) { mainClock.advanceTimeByFrame() }
        assertEquals(before, waited, "it is still within the limit")
        repeat(WAIT_LIMIT_FRAMES - 900) { mainClock.advanceTimeByFrame() }
        assertTrue(waited > before, "a transition that never ends holds it up only until the limit")
    }

    /** A UIKit modal that the app itself dismisses, which can take longer than all retries. */
    @Test
    fun aSheetReturnsAfterASlowDismissalThatIsNotOfThisLibrary() = runComposeUiTest {
        sheet.lose()
        val modal = UIViewController(nibName = null, bundle = null)
        sheet.onScreen = modal
        sheet.dismissing = modal
        mainClock.autoAdvance = false
        setContent {
            LaunchedEffect(Unit) {
                presentWithRetry(
                    driver = SheetPresentationDriver(retryBudget = 120),
                    present = { sheet.presenter.present(NativeSheetDetent.Large) },
                    awaitFrame = { sheet.presenter.presentationHost.awaitRetryFrame(sheet.presenter::isTaken) },
                    onGaveUp = sheet.presenter::presentationGaveUp,
                )
            }
        }
        repeat(300) { mainClock.advanceTimeByFrame() }
        val first = sheet.built.single()
        assertEquals(listOf(1, 0), listOf(sheet.requests, sheet.closed), "UIKit is not asked, and nothing is reported")
        assertEquals(sheet.root, first.parentViewController)

        sheet.onScreen = null
        sheet.dismissing = null
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(first, sheet.onScreen)
        assertEquals(listOf(2, 0), listOf(sheet.requests, sheet.closed))
    }

    /** The alert has left the screen, but UIKit still names it as what presents the sheet. */
    @Test
    fun aSheetReturnsAfterAControllerThatHasLeftIsSlowToLetItGo() = runComposeUiTest {
        val stack = StackFixture().run { open(first) }
        val sheet = assertNotNull(stack.below.over)
        val held = holdDetachments()
        stack.close()
        assertNull(stack.base.over)
        assertSame(stack.below, sheet.under)
        mainClock.autoAdvance = false
        setContent {
            LaunchedEffect(Unit) {
                presentWithRetry(
                    driver = SheetPresentationDriver(retryBudget = 120),
                    present = { stack.first.present(NativeSheetDetent.Large) },
                    awaitFrame = { stack.first.presentationHost.awaitRetryFrame(stack.first::isTaken) },
                    onGaveUp = stack.first::presentationGaveUp,
                )
            }
        }
        repeat(300) { mainClock.advanceTimeByFrame() }
        assertEquals(0, stack.closed, "the caller still wants it")
        assertNull(stack.base.over)

        held.single()()
        runMainLoop()
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertSame(sheet, stack.base.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    /** UIKit is slow to detach the upper sheet from the lower one. */
    @Test
    fun sheetsAreKeptAtOnceAndReturnOnceUIKitHasDetachedThem() {
        val stack = StackFixture().run { open(first, second) }
        val lower = assertNotNull(stack.below.over)
        val upper = assertNotNull(lower.over)
        val held = holdDetachments()
        stack.close()
        assertEquals<Any?>(stack.base, lower.parentViewController, "Compose must see it as still in use")
        assertEquals<Any?>(stack.base, upper.parentViewController, "also while it is still attached to the lower one")
        assertSame(lower, upper.under)
        assertFalse(stack.first.present(NativeSheetDetent.Large), "it would bring the upper one along")
        assertNull(stack.base.over)

        held.single()()
        runMainLoop()
        assertEquals(1, dismissals, "only of the lowest: UIKit detaches the others by itself")
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        assertSame(lower, stack.base.over)
        assertSame(upper, lower.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    @Test
    fun aChangedAlertWaitsUntilTheSheetIsDetachedFromTheOldOne() {
        val stack = StackFixture()
        val alert = stack.alert()
        fun ask(title: String) = alert.present(spec(title), {}, {})
        ask("Before")
        assertTrue(ask("Before"))
        val old = assertNotNull(stack.below.over)
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        val sheet = assertNotNull(old.over)
        val held = holdDetachments()
        assertFalse(ask("After"))
        assertNull(stack.below.over)
        assertSame(old, sheet.under)
        repeat(5) { assertFalse(ask("After")) }
        assertNull(stack.below.over, "the sheet is still attached to the old one")
        val otherWindow = StackFixture().run { open(first) }
        assertNotNull(otherWindow.below.over, "another window need not wait")
        otherWindow.dispose()

        held.first()()
        heldDetachments = null
        runMainLoop()
        ask("After")
        assertNotNull(stack.below.over)
        assertTrue(ask("After"))
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertSame(sheet, stack.below.over?.over)
        alert.dispose()
        stack.dispose()
    }

    /** Its composition goes with the screen that closes, while UIKit still attaches a sheet that returns to it. */
    @Test
    fun aSheetInsideOneThatClosesIsNotDismissedAgainWhenItsScreenEnds() {
        val stack = StackFixture()
        val inside = stack.sheet(root = stack.below)
        stack.open(inside, stack.first)
        val nested = assertNotNull(stack.below.over)
        val sheet = assertNotNull(nested.over)
        val held = holdDetachments()
        stack.close()
        assertFalse(inside.presentationHost in waitingHosts, "its screen has gone")
        inside.dispose()
        assertEquals(1, dismissals, "UIKit is detaching what is over it already")
        assertSame(nested, sheet.under)
        assertFalse(stack.first.present(NativeSheetDetent.Large))

        held.single()()
        runMainLoop()
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertSame(sheet, stack.base.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    @Test
    fun aSheetWaitsForAsLongAsEitherOfUIKitsGettersStillNamesTheOther() {
        for (isNamedByTheOldPresenter in listOf(true, false)) {
            val stack = StackFixture().run { open(first) }
            val sheet = assertNotNull(stack.below.over)
            val held = holdDetachments()
            stack.close()
            if (isNamedByTheOldPresenter) sheet.namesItsPresenter = false else stack.below.namesWhatIsOverIt = false
            runMainLoop()
            assertFalse(stack.first.present(NativeSheetDetent.Large))
            held.single()()
            runMainLoop()
            sheet.namesItsPresenter = true
            assertTrue(stack.first.present(NativeSheetDetent.Large))
            assertSame(sheet, stack.base.over)
            heldDetachments = null
            stack.dispose()
        }
    }

    /** The sheet has to wait with its dismissal, and meanwhile the one below it leaves and takes it along. */
    @Test
    fun aDismissalThatWaitedEndsWithTheOneThatTookItsSheetAlong() = dismissalThatWaited(namesItsPresenter = true)

    /** Its presenter is still attached to it, so UIKit has not finished with either. */
    @Test
    fun aDismissalThatWaitedAlsoEndsWithTheOtherWhenItsSheetNoLongerNamesItsPresenter() =
        dismissalThatWaited(namesItsPresenter = false)

    /** The upper one looks again before the lower one has asked UIKit, so nothing else says yet that both are leaving. */
    @Test
    fun anUpperDismissalThatLooksAgainFirstStillEndsWithTheLowerOne() =
        dismissalThatWaited(namesItsPresenter = false, upperFirst = true)

    private fun dismissalThatWaited(namesItsPresenter: Boolean, upperFirst: Boolean = false) {
        val stack = StackFixture().run { open(first, second) }
        val sheet = assertNotNull(stack.below.over)
        sheet.arriving = true
        if (upperFirst) stack.first.dispose()
        sheet.namesItsPresenter = namesItsPresenter
        stack.close()
        if (!upperFirst) stack.first.dispose()
        assertTrue(leavingControllers.containsObject(sheet))
        sheet.arriving = false
        val held = holdDetachments()
        runMainLoop()
        assertTrue(leavingControllers.containsObject(sheet), "UIKit has not detached all of them yet")
        held.single()()
        runMainLoop()
        sheet.namesItsPresenter = true
        assertFalse(leavingControllers.containsObject(sheet))
        assertEquals(1, dismissals)
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    private fun runMainLoop() = NSRunLoop.currentRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.1))

    /** The screen moves to another window while UIKit still attaches both sheets to what has left the first one. */
    @Test
    fun aSheetWhoseScreenMovesToAnotherWindowAlsoWaitsUntilItIsDetached() {
        val stack = StackFixture()
        val held = holdDetachments()
        stack.open(stack.first, stack.second)
        val lower = assertNotNull(stack.below.over)
        dismissWithAllOver(stack.below, animated = true)
        assertSame(stack.below, lower.under)
        val other = UIWindow(frame = stack.window.bounds)
        other.addSubview(stack.base.view)
        assertEquals<Any?>(other, stack.base.view.window)
        repeat(5) {
            assertFalse(stack.first.present(NativeSheetDetent.Large), "UIKit still attaches it to the old one")
            assertFalse(stack.second.present(NativeSheetDetent.Large))
        }
        assertNull(stack.base.over)

        held.single()()
        runMainLoop()
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        assertSame(lower, stack.base.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    /** The screen moves while the lower controller is still leaving, so nothing is over it where it is now. */
    @Test
    fun aSheetWhoseScreenMovesDuringTheDismissalAlsoWaitsUntilItIsDetached() {
        val stack = StackFixture().run { open(first) }
        val sheet = assertNotNull(stack.below.over)
        val held = hold(stack.base)
        stack.close()
        val other = UIWindow(frame = stack.window.bounds)
        other.addSubview(stack.base.view)
        stack.base.over = null
        repeat(5) { assertFalse(stack.first.present(NativeSheetDetent.Large), "UIKit still attaches it to the old one") }
        assertNull(stack.base.over)
        assertSame(stack.below, sheet.under)

        stack.base.held = null
        held.single()()
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertSame(sheet, stack.base.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    @Test
    fun aSheetWhoseOwnScreenLeavesIsNotLost() {
        sheet.presenter.present(NativeSheetDetent.Large)
        assertNull(sheet.presenter.leftWith(listOf(sheet.root, sheet.built.single())))
        assertEquals(0, sheet.presenter.timesLost)
        flow.show()
        assertNull(flow.presenter.leftWith(listOf(flow.host, flow.navigation)))
        assertEquals(1, flow.presentationsNeeded)
    }

    @Test
    fun aStepSheetThatLeftWithAnotherReturnsWithTheStepsOfItsCaller() {
        loseFlow()
        assertEquals(flow.host, flow.navigation.parentViewController, "Compose must see it as still in use")
        assertEquals(2, flow.presentationsNeeded)
        flow.steps("lists", "items", "item")
        assertTrue(flow.presenter.present())

        val (first, second) = flow.driver.presented
        assertSame(first, second)
        assertNull(flow.navigation.parentViewController)
        assertEquals(listOf<Any>("lists", "items", "item"), flow.built.map { it.first })
        assertEquals(flow.built.map { it.second }, flow.controllers)
        assertEquals(emptyList(), flow.events)
        flow.systemDidDismiss()
        assertEquals(listOf("request", "dismissed"), flow.events)
    }

    /** Also before UIKit has finished taking it away, when nothing has asked for its return yet. */
    @Test
    fun aStepSheetWithdrawnWhileItIsLeavingWithAnotherGivesUpItsTurn() {
        flow.show()
        val gone = assertNotNull(flow.presenter.leftWith(listOf(flow.navigation)))
        flow.presenter.presentationHost.awaitTurn()
        flow.change { copy(presented = false) }
        assertFalse(flow.presenter.presentationHost in waitingHosts, "it would hold up everything after it")
        gone()
        assertEquals(1, flow.presentationsNeeded)
        assertFalse(flow.presenter.presentationHost in waitingHosts)
        assertEquals(listOf("dismissed"), flow.events)
    }

    @Test
    fun aStepSheetWithdrawnWhileItIsAwayIsDismissedOnce() {
        loseFlow()
        flow.change { copy(presented = false) }
        flow.driver.completeDismissals()
        assertTrue(flow.presenter.present())
        assertEquals(1, flow.driver.presented.size)
        assertEquals(listOf("dismissed"), flow.events)
    }

    /** UIKit would also take away the sheet that is still attached to it, which then loses its place. */
    @Test
    fun aStepSheetWithdrawnWhileItIsStillAttachedIsNotDismissedAgainAndEndsOnceItIsDetached() {
        loseFlow()
        val detachment = Detachment(null, listOf(UIViewController(nibName = null, bundle = null), flow.navigation))
        detachments += detachment
        cleanups += { detachments -= detachment }
        val dismissals = flow.driver.dismissed.size
        flow.change { copy(presented = false) }
        assertEquals(dismissals, flow.driver.dismissed.size)
        assertEquals(emptyList(), flow.events)
        detachments -= detachment
        detachment.whenDetached.forEach { it() }
        assertEquals(listOf("dismissed"), flow.events)
    }

    @Test
    fun aStepSheetDisposedWhileItIsAwayReportsNothing() {
        loseFlow()
        flow.presenter.dispose()
        flow.driver.completeDismissals()
        assertNull(flow.navigation.parentViewController)
        assertTrue(flow.presenter.present())
        assertEquals(1, flow.driver.presented.size)
        assertEquals(emptyList(), flow.events)
    }

    @Test
    fun aStepSheetThatCannotReturnIsReportedAsClosedOnce() {
        loseFlow()
        val navigation = flow.navigation
        flow.driver.holdPresentations = true
        repeat(3) { assertFalse(flow.presenter.present(), "UIKit refuses it") }
        assertEquals(flow.host, navigation.parentViewController)
        leavingControllers.addObject(navigation)
        flow.presenter.presentationGaveUp()
        assertNull(navigation.parentViewController, "nothing keeps it any longer")
        assertFalse(leavingControllers.containsObject(navigation))
        flow.driver.completeDismissals()
        assertEquals(listOf("request", "dismissed"), flow.events)
    }

    @Test
    fun aStepSheetThatChangesItsStyleWhileItIsAwayIsReplaced() {
        loseFlow()
        flow.change { copy(presentation = NativeStepPresentation.FullScreen) }
        flow.driver.completeDismissals()
        assertTrue(flow.presenter.present())
        assertEquals(2, flow.driver.presented.distinct().size)
        assertEquals(emptyList(), flow.events)
    }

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
        val gone = assertNotNull(presenter.leftWith(listOf(first)))
        frames()
        assertEquals(0, presenter.timesLost, "nothing is asked for while UIKit still animates")
        first.dismissViewControllerAnimated(true, completion = null)
        first.confirm()
        gone()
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
        cleanups += lower::dispose
        val upper = uiKit.childPresenter(parent = uiKit.alerts.single()).apply { present(spec("Upper"), {}, {}) }
        cleanups += upper::dispose
        val (below, above) = uiKit.alerts

        assertNull(lower.leftWith(listOf(above)))
        assertNull(upper.leftWith(listOf(above, below)))
        assertEquals(listOf(0, 0), listOf(lower.timesLost, upper.timesLost))
        assertNotNull(lower.leftWith(listOf(above, below)))()
        assertEquals(1, lower.timesLost)

        lower.dispose()
        upper.dispose()
        assertEquals(emptySet(), alertPresenters.intersect(setOf(lower, upper)))
    }

    /** A controller whose place in UIKit's chain of presented controllers, and arrival, the test decides. */
    private inner class Link : UIViewController(nibName = null, bundle = null) {
        var over: Link? = null
        var under: Link? = null
        var arriving = false

        /** Set, UIKit dismisses what is under it although it is still arriving. */
        var arrivingIsIgnored = false
        var namesItsPresenter = true
        var namesWhatIsOverIt = true

        /** Set, it holds the next dismissals of this controller, and runs them when the test says so. */
        var held: MutableList<() -> Unit>? = null

        /** A page inside this, as the content of a sheet is. What the page presents, UIKit presents from this. */
        fun page() = Link().also {
            it.container = this
            addChildViewController(it)
        }
        private var container: Link? = null

        /** Set, UIKit goes on naming what was over this after that has left, until the test says so. */
        var letsGoLate = false
        override fun presentedViewController(): UIViewController? =
            (container ?: this).run { over.takeIf { namesWhatIsOverIt } }
        override fun presentingViewController(): UIViewController? = under.takeIf { namesItsPresenter }
        override fun isBeingPresented(): Boolean = arriving
        override fun dismissViewControllerAnimated(flag: Boolean, completion: (() -> Unit)?) {
            // The worst that UIKit may do meanwhile: neither dismiss nor complete.
            if (generateSequence(over) { it.over }.any { it.arriving && !it.arrivingIsIgnored }) return
            dismissals++
            // As UIKit does: what is over it leaves, or it does when nothing is.
            val leaving = over ?: this
            var isDone = false
            val dismiss = dismiss@{
                if (isDone) return@dismiss
                isDone = true
                val overIt = generateSequence(leaving.over) { it.over }.toList()
                leaving.leave()
                // Once: by then they can be in another chain.
                var isAttached = true
                val detach = {
                    if (isAttached) overIt.forEach { it.leave() }
                    isAttached = false
                }
                // By itself, now or later.
                heldDetachments?.takeIf { overIt.isNotEmpty() }?.let { it += detach } ?: detach()
                completion?.invoke()
            }
            held?.let { it += { dismiss() } } ?: dismiss()
        }

        init {
            links += this
        }

        fun letGo() {
            arriving = false
            over = null
            under = null
        }

        private fun leave() {
            if (under?.over === this && under?.letsGoLate != true) under?.over = null
            under = null
            view.removeFromSuperview()
        }

        fun put(controller: UIViewController) {
            val presenter = container ?: this
            presenter.over = (controller as Link).also { it.under = presenter }
            presenter.view.window?.addSubview(controller.view)
        }
    }

    /** Two sheets of one screen over a third controller. [close] takes that one away, and both sheets with it. */
    private inner class StackFixture {
        val base = Link()
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0)).apply { rootViewController = base }
        val below = Link()
        var closed = 0
        var arrivesSlowly = false

        /** How often UIKit was asked to present a sheet. */
        var asked = 0

        /** The sheets whose caller has heard of a dismissal, and those that UIKit has taken. */
        val reported = mutableListOf<IosSheetPresenter>()
        val presented = mutableListOf<IosSheetPresenter>()
        val first = sheet()
        val second = sheet()

        init {
            base.view.setFrame(window.bounds)
            window.addSubview(base.view)
            base.put(below)
            cleanups.add(0) {
                dispose()
            }
        }

        fun open(vararg sheets: IosSheetPresenter) = apply {
            sheets.forEach { assertTrue(it.present(NativeSheetDetent.Large)) }
        }

        /** An alert of the same screen. UIKit has shown it as soon as it takes it. */
        fun alert() = IosAlertPresenter(
            host = IosPresentationHost(root = base, isAttachedToWindow = { true }),
            controllerFactory = { _, _, _, _ -> Link() },
            presentController = { target, controller, onPresented ->
                (target as Link).put(controller)
                (controller as Link).arriving = arrivesSlowly
                onPresented()
            },
        ).also { cleanups += it::dispose }

        fun sheet(root: Link = base): IosSheetPresenter {
            lateinit var sheet: IosSheetPresenter
            sheet = sheetThat(root, onDismissed = { reported += sheet }, onPresented = { presented += sheet })
            return sheet
        }

        private fun sheetThat(root: Link, onDismissed: () -> Unit, onPresented: () -> Unit) = IosSheetPresenter(
            host = root,
            onDismissedByUser = { closed++; onDismissed() },
            controllerFactory = { Link() },
            presentationHost = IosPresentationHost(root = root, isAttachedToWindow = { true }),
            presentController = { target, controller, onShown ->
                asked++
                onPresented()
                (target as Link).put(controller)
                (controller as Link).arriving = arrivesSlowly
                onShown()
            },
        ).also { cleanups += it::dispose }

        fun close() = dismissWithAllOver(below, animated = true)

        fun dispose() {
            listOf(first, second).forEach { it.dispose() }
        }
    }

    @Test
    fun sheetsReturnInTheOrderTheyHadWhicheverAsksFirst() {
        val stack = StackFixture().run { open(first, second) }
        stack.close()
        repeat(3) { assertFalse(stack.second.present(NativeSheetDetent.Large), "the lower one is not back") }
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    @Test
    fun aSheetDoesNotWaitForALowerOneThatNoLongerReturns() {
        val stack = StackFixture().run { open(first, second) }
        stack.close()
        stack.first.dispose()
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        stack.dispose()
    }

    @Test
    fun waitingForTheLowerSheetToReturnAndArriveUsesNoRetry() = runComposeUiTest {
        val stack = StackFixture().run { open(first, second) }
        stack.close()
        mainClock.autoAdvance = false
        setContent { Ask(stack.second) }
        val frames = { repeat(200) { mainClock.advanceTimeByFrame() } }
        frames()
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        val lower = assertNotNull(stack.base.over)
        lower.arriving = true
        frames()
        assertEquals(0, stack.closed, "the lower one is still arriving")
        assertNull(lower.over)
        lower.arriving = false
        frames()
        assertNotNull(lower.over, "the upper one is back")
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    @Test
    fun aNewcomerWaitsWithoutARetryUntilWhatReturnsIsBack() = runComposeUiTest {
        val stack = StackFixture().run { open(first) }
        val newcomer = stack.sheet()
        stack.close()
        mainClock.autoAdvance = false
        setContent { Ask(newcomer) }
        repeat(200) { mainClock.advanceTimeByFrame() }
        assertNull(stack.base.over, "the one that returns goes first")
        stack.open(stack.first)
        repeat(200) { mainClock.advanceTimeByFrame() }
        assertNotNull(stack.base.over?.over, "the newcomer is up")
        assertEquals(0, stack.closed)
        newcomer.dispose()
    }

    @Test
    fun anAlertThatChangesAfterItsReturnKeepsItsPlaceBelowTheSheetThatIsStillAway() {
        val stack = StackFixture()
        val alert = stack.alert()
        fun ask(title: String) = alert.present(spec(title), {}, {})
        ask("Lower")
        assertTrue(ask("Lower"))
        stack.open(stack.second)
        stack.close()
        ask("Lower")
        assertTrue(ask("Lower"), "it is back")
        assertFalse(ask("Lower changed"), "it is replaced")
        assertNull(stack.base.over)
        assertFalse(stack.second.present(NativeSheetDetent.Large), "the changed alert goes first")
        ask("Lower changed")
        assertTrue(ask("Lower changed"))
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        assertEquals(0, stack.closed)
        alert.dispose()
        stack.dispose()
    }

    /** With the lowest one closing or not. UIKit has dismissed a [Link] at once, so the new one can follow at once. */
    @Test
    fun aSheetWithChangedChromeKeepsItsPlaceBelowTheOneOverIt() {
        // Not a title: the bar for its button makes a navigation controller, which cannot be a [Link].
        val changed = IosSheetChrome(transparent = true)
        for (lowerCloses in listOf(false, true)) {
            val stack = StackFixture().run { open(first, second) }
            val old = assertNotNull(stack.below.over)
            if (lowerCloses) {
                stack.close()
                assertFalse(stack.second.present(NativeSheetDetent.Large), "the lower one goes first")
            }
            assertTrue(stack.first.present(NativeSheetDetent.Large, changed))
            assertTrue(stack.second.present(NativeSheetDetent.Large))
            val lower = assertNotNull(if (lowerCloses) stack.base.over else stack.below.over)
            assertNotSame(old, lower)
            assertNotNull(lower.over)
            assertNull(old.parentViewController)
            assertEquals(0, stack.closed)
            stack.dispose()
        }
    }

    /** The old one still waits with its dismissal, and the new one is up already, in the window its screen moved to. */
    @Test
    fun whatReplacesAnotherIsNotQueuedAgainOnceItIsUp() {
        val changed = IosSheetChrome(transparent = true)
        for (kind in listOf("sheet", "alert")) {
            val stack = StackFixture()
            val alert = stack.alert()
            fun ask(isChanged: Boolean): Boolean = when {
                kind == "alert" -> alert.present(spec(if (isChanged) "After" else "Before"), {}, {})
                isChanged -> stack.first.present(NativeSheetDetent.Large, changed)
                else -> stack.first.present(NativeSheetDetent.Large)
            }
            ask(isChanged = false)
            assertTrue(ask(isChanged = false))
            val old = assertNotNull(stack.below.over)
            stack.open(stack.second)
            val upper = assertNotNull(old.over)
            upper.arriving = true
            assertFalse(ask(isChanged = true), "the upper one is still arriving")

            UIWindow(frame = stack.window.bounds).addSubview(stack.base.view)
            stack.base.over = null
            ask(isChanged = true)
            assertTrue(ask(isChanged = true), kind)
            assertNotSame(old, assertNotNull(stack.base.over))
            upper.arriving = false
            runMainLoop()
            assertNull(old.under, "the old one has left")
            assertTrue(stack.second.present(NativeSheetDetent.Large), "nothing is in the way of the upper sheet")
            assertEquals(waitingBefore, waitingHosts.toList(), kind)
            alert.dispose()
            stack.dispose()
        }
    }

    /** As before, and the new one is away again, over a sheet of the other window, when the old one leaves. */
    @Test
    fun whatReplacedAnotherKeepsTheNewPlaceItHasSinceTaken() {
        val changed = IosSheetChrome(transparent = true)
        for (kind in listOf("sheet", "alert", "alert that is not seen yet")) {
            val isAlert = kind != "sheet"
            val stack = StackFixture()
            val alert = stack.alert()
            fun ask(isChanged: Boolean): Boolean = when {
                isAlert -> alert.present(spec(if (isChanged) "After" else "Before"), {}, {})
                isChanged -> stack.first.present(NativeSheetDetent.Large, changed)
                else -> stack.first.present(NativeSheetDetent.Large)
            }
            ask(isChanged = false)
            assertTrue(ask(isChanged = false))
            val old = assertNotNull(stack.below.over)
            stack.open(stack.second)
            val upper = assertNotNull(old.over)
            upper.arriving = true
            assertFalse(ask(isChanged = true))

            val other = StackFixture().run { open(first) }
            other.window.addSubview(stack.base.view)
            stack.base.over = other.below
            ask(isChanged = true)
            if (kind != "alert that is not seen yet") assertTrue(ask(isChanged = true), kind)
            other.close()
            stack.base.over = null
            if (isAlert) assertFalse(ask(isChanged = true))
            val inOrder = waitingHosts - waitingBefore.toSet()
            assertEquals(2, inOrder.size, kind)
            assertSame(other.first.presentationHost, inOrder.first())

            upper.arriving = false
            runMainLoop()
            assertNull(old.under, "the old one has left")
            assertEquals(inOrder, waitingHosts.filter { it in inOrder }, "$kind: the lower one still goes first")
            alert.dispose()
            stack.dispose()
            other.dispose()
        }
    }

    /** The first change waits for the upper sheet to arrive. The second one must not lose the place. */
    @Test
    fun aSheetWhoseChromeChangesTwiceWhileAnotherArrivesKeepsItsPlace() {
        val stack = StackFixture().run { open(first, second) }
        val old = assertNotNull(stack.below.over)
        val upper = assertNotNull(old.over)
        upper.arriving = true
        assertFalse(stack.first.present(NativeSheetDetent.Large, IosSheetChrome(transparent = true)))
        assertFalse(stack.first.present(NativeSheetDetent.Large, IosSheetChrome()))
        assertSame(old, stack.below.over, "the upper one is still arriving")
        upper.arriving = false
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.2))
        assertNull(stack.below.over)

        assertFalse(stack.second.present(NativeSheetDetent.Large), "the changed one goes first")
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertTrue(stack.second.present(NativeSheetDetent.Large))
        assertNotSame(old, stack.below.over)
        assertSame(upper, stack.below.over?.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    /** On iOS 18.6 UIKit sometimes does not end the arrival of a sheet until something else is presented. */
    @Test
    fun whatIsNewIsPresentedOverAnArrivalAtOnce() {
        val stack = StackFixture()
        stack.below.arriving = true
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        stack.dispose()
    }

    @Test
    fun anArrivalThatNeverEndsIsReportedToEachThatWaitsBehindIt() = runComposeUiTest {
        val stack = StackFixture().run { open(first, second) }
        val newcomer = stack.sheet()
        stack.close()
        stack.open(stack.first)
        val lower = assertNotNull(stack.base.over)
        lower.arriving = true
        stack.asked = 0
        mainClock.autoAdvance = false
        // The new one asks first, and has no retry left if it counts while the other still has its turn.
        setContent { listOf(newcomer, stack.second).forEach { Ask(it) } }
        repeat(1_000) { mainClock.advanceTimeByFrame() }
        assertEquals(0, stack.closed, "it can still arrive")
        repeat(400) { mainClock.advanceTimeByFrame() }
        assertEquals(listOf(stack.second), stack.reported, "the caller of the one that was to return hears of it")
        assertEquals(1, stack.asked, "the new one is held up no longer")
        assertSame(newcomer, stack.presented.last())
        assertEquals(waitingBefore, waitingHosts.toList())
        newcomer.dispose()
        lower.arriving = false
        stack.dispose()
    }

    @Test
    fun theLimitStartsAgainWithEachOneThatIsBack() = runComposeUiTest {
        val stack = StackFixture()
        val third = stack.sheet()
        stack.open(stack.first, stack.second, third)
        stack.close()
        stack.arrivesSlowly = true
        stack.open(stack.first)
        var lower = assertNotNull(stack.base.over)
        mainClock.autoAdvance = false
        setContent { listOf(stack.second, third).forEach { Ask(it) } }
        repeat(2) {
            repeat(900) { mainClock.advanceTimeByFrame() }
            assertNull(lower.over)
            lower.arriving = false
            repeat(5) { mainClock.advanceTimeByFrame() }
            lower = assertNotNull(lower.over)
        }
        assertEquals(0, stack.closed, "each arrived within the limit")
        third.dispose()
        stack.dispose()
    }

    @Test
    fun aDismissalThatUIKitDoesNotEndIsReportedToEachThatWasToReturnAndHoldsUpNothingElse() {
        val stack = StackFixture().run { open(first, second) }
        val sheets = listOf(assertNotNull(stack.below.over), assertNotNull(stack.below.over?.over))
        val alert = stack.alert()
        alert.present(spec("Upper"), {}, {})
        assertTrue(alert.present(spec("Upper"), {}, {}))
        var alertReports = 0
        alert.host.onNoReturn = { alert.host.endTurn(); alertReports++ }
        val held = hold(stack.base)
        stack.close()
        assertTrue(stack.first.presentationHost in waitingHosts)
        var gone = 0
        onceGone(sheets[0]) { gone++ }
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(listOf(stack.first, stack.second), stack.reported)
        assertEquals(1, alertReports)
        assertEquals(waitingBefore, waitingHosts.toList())
        assertEquals(0, detachments.size)
        assertEquals(1, gone, "what waits for it is told")
        onceGone(sheets[0]) { gone++ }
        assertEquals(2, gone, "also what asks later")
        (sheets + stack.below).forEach { assertFalse(leavingControllers.containsObject(it), "UIKit may never end it") }

        held.forEach { it() }
        runMainLoop()
        listOf(stack.first, stack.second).forEach { assertEquals(0, it.timesLost, "it has closed for its caller") }
        assertEquals(0, alert.timesLost)
        sheets.forEach {
            assertNull(it.parentViewController)
            assertFalse(leavingControllers.containsObject(it))
        }
        assertFalse(leavingControllers.containsObject(stack.below))
        assertEquals(2, stack.closed)
        stack.dispose()
    }

    @Test
    fun aDismissalThatUIKitDoesNotEndReportsNothingToACallerThatHasClosedItsSheet() {
        val stack = StackFixture().run { open(first) }
        hold(stack.base)
        stack.close()
        stack.first.dispose()
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(0, detachments.size)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    /** The lower dismissal never ends, and a newer one below it takes the upper sheet off the screen. */
    @Test
    fun aSheetThatANewerDismissalTakesAlongIsReportedWhenTheOlderOneDoesNotEnd() {
        val stack = StackFixture().run { open(first, second) }
        hold(stack.below)
        stack.first.dispose()
        val older = detachments.single()
        stack.close()
        assertNull(stack.base.over)
        assertEquals(listOf(older), detachments.toList())
        older.framesLeft = 0
        runMainLoop()
        assertEquals(1, stack.closed)
        assertEquals(0, detachments.size)
        stack.dispose()
    }

    @Test
    fun aStepSheetThatANewerDismissalTakesAlongIsReportedWhenTheOlderOneDoesNotEnd() {
        class Below(var over: UIViewController?) : UIViewController(nibName = null, bundle = null) {
            var under: UIViewController? = null
            var completes = false
            override fun presentedViewController() = over
            override fun presentingViewController() = under
            override fun dismissViewControllerAnimated(flag: Boolean, completion: (() -> Unit)?) {
                if (completes) completion?.invoke()
            }
        }
        flow.show()
        val host = flow.presenter.presentationHost
        val upper = Below(flow.navigation)
        val lower = Below(upper).also { upper.under = it }
        val base = Below(lower).also { lower.under = it }
        dismissWithAllOver(upper, animated = true)
        val older = detachments.single()
        assertSame(older, host.returnsAfter)
        base.completes = true
        flow.hostTakesPresentations = false
        dismissWithAllOver(lower, animated = true)
        listOf(base, lower, upper).forEach { it.over = null; it.under = null }
        runMainLoop()
        assertEquals(listOf(older), detachments.toList())
        older.framesLeft = 0
        runMainLoop()
        assertEquals(listOf("request", "dismissed"), flow.events)
        assertEquals(1, flow.presentationsNeeded, "it has closed for its caller")
        assertFalse(host in waitingHosts)
    }

    /** UIKit still attaches the old one when the caller opens the step sheet again, and lets it go later or never. */
    @Test
    fun aStepSheetReopenedAfterTheLimitOpensOnceUIKitHasFinishedOrIsReported() {
        flow.show()
        val old = flow.navigation
        assertNotNull(flow.presenter.leftWith(listOf(old)))
        flow.presenter.presentationGaveUp(isFinal = true)
        assertEquals(listOf("request", "dismissed"), flow.events)
        flow.takenLate = old
        fun reopen() {
            flow.events.clear()
            flow.change { copy(presented = false) }
            flow.change { copy(presented = true) }
            assertFalse(flow.presenter.present(), "the old one is still there")
        }
        reopen()
        flow.presenter.presentationGaveUp()
        assertEquals(listOf("request", "dismissed"), flow.events)
        reopen()
        flow.takenLate = null
        flow.hostTakesPresentations = false
        assertTrue(flow.presenter.present())
        assertEquals(2, flow.driver.presented.distinct().size)
        assertEquals(emptyList(), flow.events)
    }

    @Test
    fun sheetsThatUIKitDetachesTooLateAreReportedAndHoldUpNothingElse() {
        val detach = holdDetachments()
        val stack = StackFixture().run { open(first, second) }
        val newcomer = stack.sheet()
        stack.close()
        var gone = 0
        onceGone(assertNotNull(detachments.single().leaving[1])) { gone++ }
        assertFalse(newcomer.present(NativeSheetDetent.Large), "UIKit can still detach them")
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(1, gone)
        assertEquals(listOf(stack.first, stack.second), stack.reported)
        assertEquals(0, detachments.size)
        assertTrue(newcomer.present(NativeSheetDetent.Large))
        detach.forEach { it() }
        runMainLoop()
        listOf(stack.first, stack.second).forEach { assertEquals(0, it.timesLost, "none of them is asked for again") }
        assertEquals(2, stack.closed)
        newcomer.dispose()
        stack.dispose()
    }

    @Test
    fun nothingThatWaitsForUIKitOutlivesItsTest() {
        val stack = StackFixture().run { open(first) }
        var ended = 0
        stack.base.letsGoLate = true
        dismissWithAllOver(stack.below, animated = true, onDismissed = { ended++ })
        runMainLoop()
        assertEquals(0, ended, "UIKit still names what has left")
        val other = StackFixture()
        other.below.arriving = true
        dismissWithAllOver(other.below, animated = true, onDismissed = { ended++ })
        runMainLoop()
        assertEquals(1, detachments.size, "the other one is not even asked for yet")
        endWhatStillWaits()
        assertEquals(2, ended)
        runMainLoop()
        assertEquals(2, ended)
        assertEquals(0, detachments.size)
    }

    @Test
    fun theDismissalAndTheDetachmentShareOneLimit() {
        val detach = holdDetachments()
        val stack = StackFixture().run { open(first) }
        val held = hold(stack.base)
        stack.close()
        detachments.single().framesLeft = 5
        held.forEach { it() }
        assertTrue(detachments.single().framesLeft <= 5, "what the dismissal has used is gone")
        repeat(10) { runMainLoop() }
        assertEquals(1, stack.closed)
        assertEquals(0, detachments.size)
        detach.forEach { it() }
        stack.dispose()
    }

    @Test
    fun theCallerOfTheClosedOneAlsoHearsOnceWhenUIKitDoesNotEndIt() {
        val stack = StackFixture()
        val held = hold(stack.below)
        var dismissed = 0
        dismissWithAllOver(stack.below, animated = true, onDismissed = { dismissed++ })
        assertEquals(0, dismissed)
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(1, dismissed)
        held.toList().forEach { it() }
        runMainLoop()
        assertEquals(1, dismissed, "it has been told")
        stack.dispose()
    }

    @Test
    fun oneWithNothingOverItHasLeftOnlyOnceUIKitHasDetachedIt() {
        val stack = StackFixture()
        stack.base.letsGoLate = true
        var dismissed = 0
        dismissWithAllOver(stack.below, animated = true, onDismissed = { dismissed++ })
        runMainLoop()
        assertEquals(0, dismissed, "what replaces it could be refused")
        stack.base.letsGoLate = false
        stack.base.over = null
        runMainLoop()
        assertEquals(1, dismissed)
        stack.dispose()
    }

    /** Its presenter has let go of it, and it still names that presenter. */
    @Test
    fun nothingIsPresentedInTheWindowUntilTheOldOneIsDetached() {
        val stack = StackFixture()
        stack.base.letsGoLate = true
        dismissWithAllOver(stack.below, animated = true)
        stack.base.letsGoLate = false
        stack.base.over = null
        stack.below.under = stack.base
        val newcomer = stack.sheet()
        repeat(3) { assertFalse(newcomer.present(NativeSheetDetent.Large), "UIKit could refuse it") }
        assertEquals(0, stack.asked)
        stack.below.under = null
        runMainLoop()
        assertTrue(newcomer.present(NativeSheetDetent.Large))
        newcomer.dispose()
        stack.dispose()
    }

    /** Nothing is over it. Its retries end in the same way when it is a step sheet, which waits for the old one. */
    @Test
    fun oneThatChangesIsReportedWhenTheOldOneAloneDoesNotLeave() {
        val stack = StackFixture()
        val alert = stack.alert()
        alert.present(spec("Old"), {}, {})
        assertTrue(alert.present(spec("Old"), {}, {}))
        val old = assertNotNull(stack.below.over)
        var reports = 0
        alert.host.onNoReturn = { alert.host.endTurn(); reports++ }
        hold(old)
        hold(stack.below)
        assertFalse(alert.present(spec("New"), {}, {}), "the old one is still there")
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(1, reports)
        assertEquals(0, detachments.size)
        assertFalse(leavingControllers.containsObject(old), "UIKit may never end it")
        assertEquals(waitingBefore, waitingHosts.toList())
        alert.dispose()
        stack.dispose()
    }

    /** The attempts that already wait end with the report, also when the caller does not react to it. */
    @Test
    fun nothingIsPresentedAgainAfterTheReport() = runComposeUiTest {
        val detach = holdDetachments()
        val stack = StackFixture().run { open(first, second) }
        stack.close()
        stack.asked = 0
        mainClock.autoAdvance = false
        setContent { listOf(stack.first, stack.second).forEach { Ask(it) } }
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertTrue(stack.first.presentationHost in waitingHosts)
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(listOf(stack.first, stack.second), stack.reported)
        detach.forEach { it() }
        repeat(200) { mainClock.advanceTimeByFrame() }
        assertEquals(0, stack.asked)
        assertEquals(2, stack.closed)
        assertEquals(waitingBefore, waitingHosts.toList())
        stack.dispose()
    }

    /** The attempt waits for its first frame already when the dismissal begins, and gets none before the report. */
    @Test
    fun anAttemptThatWaitedBeforeTheDismissalBeganAlsoEndsWithTheReport() = runComposeUiTest {
        val stack = StackFixture().run { open(first) }
        hold(stack.base)
        var attempts = 0
        var gaveUp = 0
        mainClock.autoAdvance = false
        setContent {
            LaunchedEffect(Unit) {
                presentWithRetry(
                    driver = SheetPresentationDriver(retryBudget = 120),
                    present = { attempts++; false },
                    awaitFrame = stack.first.presentationHost::awaitRetryFrame,
                    onGaveUp = { gaveUp++ },
                )
            }
        }
        assertEquals(1, attempts)
        stack.close()
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(1, stack.closed)
        repeat(200) { mainClock.advanceTimeByFrame() }
        assertEquals(1, attempts)
        assertEquals(0, gaveUp)
        stack.dispose()
    }

    /** The screen of the alert has moved to another window, where its retries ended before the dismissal did. */
    @Test
    fun anAlertThatHasGivenUpElsewhereIsNotAskedForAgainWhenTheDismissalEnds() {
        val stack = StackFixture()
        val alert = stack.alert()
        alert.present(spec("Upper"), {}, {})
        assertTrue(alert.present(spec("Upper"), {}, {}))
        val held = hold(stack.base)
        stack.close()
        alert.host.endTurn()
        held.forEach { it() }
        runMainLoop()
        assertEquals(0, alert.timesLost)
        alert.dispose()
        stack.dispose()
    }

    /** UIKit ends the dismissal, and then does not detach them within what is left of the limit. */
    @Test
    fun eachIsEitherAskedForAgainOrReportedNeverBoth() {
        for (detaches in listOf(true, false)) {
            val detach = holdDetachments()
            val stack = StackFixture().run { open(first) }
            val alert = stack.alert()
            alert.present(spec("Upper"), {}, {})
            assertTrue(alert.present(spec("Upper"), {}, {}))
            var reports = 0
            alert.host.onNoReturn = { alert.host.endTurn(); reports++ }
            stack.close()
            val lost = { listOf(stack.first.timesLost, alert.timesLost) }
            assertEquals(listOf(0, 0), lost(), "UIKit still attaches them")
            assertNotNull(detachments.single().leaving[1].parentViewController, "Compose must see it as still in use")
            if (detaches) detach.forEach { it() } else detachments.single().framesLeft = 0
            runMainLoop()
            val times = if (detaches) 1 else 0
            assertEquals(listOf(times, times), lost())
            assertEquals(listOf(1 - times, 1 - times), listOf(stack.closed, reports))
            detach.forEach { it() }
            alert.dispose()
            stack.dispose()
        }
    }

    @Test
    fun aStepSheetReportedAtTheLimitIsNotAskedForAgain() {
        flow.show()
        val host = flow.presenter.presentationHost
        val detachment = Detachment(null, listOf(UIViewController(nibName = null, bundle = null), flow.navigation), listOf(host))
        val gone = assertNotNull(flow.presenter.leftWith(listOf(flow.navigation)))
        host.returnsAfter = detachment
        detachments += detachment
        gone()
        assertEquals(1, flow.presentationsNeeded, "UIKit still attaches it")
        assertNotNull(flow.navigation.parentViewController, "Compose must see it as still in use")
        detachment.giveUp()
        assertEquals(1, flow.presentationsNeeded)
        assertEquals(listOf("request", "dismissed"), flow.events)
    }

    /** It is inside the one that closes, so it does not return. UIKit still attaches what is over it. */
    @Test
    fun aStepSheetThatLeftWithTheOneBelowItHasClosedOnlyOnceUIKitHasFinished() {
        val steps = Link()
        val detachment = Detachment(null, listOf(Link(), steps, Link()))
        detachments += detachment
        cleanups += { detachments -= detachment }
        var closed = 0
        UIKitStepPresentationDriver.dismiss(steps) { closed++ }
        assertEquals(0, closed)
        detachment.end()
        assertEquals(1, closed)
        UIKitStepPresentationDriver.dismiss(steps) { closed++ }
        assertEquals(2, closed, "nothing is left to wait for")
        assertEquals(0, dismissals)
    }

    /** UIKit has let go of the upper sheet, and its own presenter still names the one that has closed. */
    @Test
    fun aSheetWaitsAlsoUntilTheClosedOneIsDetachedFromWhatPresentedIt() {
        val stack = StackFixture().run { open(first) }
        val sheet = assertNotNull(stack.below.over)
        stack.base.letsGoLate = true
        stack.close()
        assertNull(stack.below.over)
        assertFalse(stack.first.present(NativeSheetDetent.Large), "it would leave again with the closed one")
        stack.base.letsGoLate = false
        stack.base.over = null
        runMainLoop()
        assertTrue(stack.first.present(NativeSheetDetent.Large))
        assertSame(sheet, stack.base.over)
        assertEquals(0, stack.closed)
        stack.dispose()
    }

    /** UIKit reports that the old alert was shown only after it has taken it away. */
    @Test
    fun aChangedAlertKeepsItsPlaceWhenTheOldOneIsDismissedAfterItHasLeft() {
        val stack = StackFixture().run { open(first) }
        var onShown = {}
        val alert = IosAlertPresenter(
            host = IosPresentationHost(root = stack.base, isAttachedToWindow = { true }),
            controllerFactory = { _, _, _, _ -> Link() },
            presentController = { target, controller, onPresented ->
                (target as Link).put(controller)
                onShown = onPresented
            },
        ).also { cleanups += it::dispose }
        fun ask(title: String) = alert.present(spec(title), {}, {})
        ask("Old")
        assertTrue(ask("Old"))
        stack.open(stack.second)
        assertFalse(ask("New"), "the old one is still there")
        stack.close()
        val order = listOf(stack.first.presentationHost, alert.host, stack.second.presentationHost)
        assertEquals(order, waitingHosts.toList() - waitingBefore.toSet())
        onShown()
        assertEquals(order, waitingHosts.toList() - waitingBefore.toSet())
        alert.dispose()
        stack.dispose()
    }

    /** It has given up its place then, and nothing would end its turn again. */
    @Test
    fun aChangedStepSheetTakesAPlaceOnlyWhileItIsAskedFor() {
        flow.show()
        val old = flow.navigation
        flow.change { copy(presentation = NativeStepPresentation.FullScreen) }
        assertTrue(flow.presenter.replaces(old))
        flow.presenter.presentationGaveUp()
        assertFalse(flow.presenter.replaces(old))
        assertEquals(waitingBefore, waitingHosts.toList())
        flow.driver.completeDismissals()
        assertTrue(flow.presenter.present(), "it opens once the old one has left")
    }

    @Test
    fun aChangedStepSheetKeepsItsPlaceWhileTheOldOneLeavesAndIsReportedIfThatDoesNotEnd() {
        flow.show()
        val old = flow.navigation
        flow.change { copy(presentation = NativeStepPresentation.FullScreen) }
        val host = flow.presenter.presentationHost
        val detachment = Detachment(presenter = null, leaving = listOf(old), hosts = listOf(host))
        host.returnsAfter = detachment
        detachments += detachment
        flow.presenter.presentationGaveUp()
        assertTrue(host in waitingHosts)
        assertEquals(emptyList(), flow.events)
        detachment.giveUp()
        assertFalse(host in waitingHosts)
        assertEquals(listOf("request", "dismissed"), flow.events)
        flow.driver.completeDismissals()
        assertTrue(flow.presenter.present())
        assertEquals(1, flow.driver.presented.size, "its caller has heard that it closed")
    }

    /** Its caller closes it while the old one leaves, and need not say so twice before it opens again. */
    @Test
    fun aChangedStepSheetThatWasClosedMeanwhileOpensAgainAfterTheLimit() {
        flow.show()
        val old = flow.navigation
        flow.change { copy(presentation = NativeStepPresentation.FullScreen) }
        val detachment = Detachment(presenter = null, leaving = listOf(old), hosts = listOf(flow.presenter.presentationHost))
        flow.presenter.presentationHost.returnsAfter = detachment
        flow.change { copy(presented = false) }
        detachment.giveUp()
        assertEquals(listOf("dismissed"), flow.events)
        flow.driver.completeDismissals()
        flow.hostTakesPresentations = false
        flow.change { copy(presented = true) }
        assertTrue(flow.presenter.present())
        assertEquals(2, flow.driver.presented.size)
        assertEquals(listOf("dismissed"), flow.events)
    }

    @Test
    fun aSheetInsideOneThatIsAwayReturnsAfterThatOneWhicheverAsksFirst() = runComposeUiTest {
        val detach = holdDetachments()
        val stack = StackFixture().run { open(first, second) }
        val outer = assertNotNull(stack.below.over?.over)
        val child = stack.sheet(root = outer.page())
        stack.close()
        assertFalse(child.present(NativeSheetDetent.Large), "its own sheet is away")
        stack.asked = 0
        mainClock.autoAdvance = false
        setContent { listOf(child, stack.second, stack.first).forEach { Ask(it) } }
        repeat(200) { mainClock.advanceTimeByFrame() }
        assertEquals(0, stack.asked)
        detach.forEach { it() }
        runMainLoop()
        repeat(20) { mainClock.advanceTimeByFrame() }
        assertSame(outer, stack.base.over?.over)
        assertNotNull(outer.over, "the child is over its own sheet")
        assertEquals(3, stack.asked)
        assertEquals(0, stack.closed)
        child.dispose()
        stack.dispose()
    }

    /** UIKit raises an exception for a child that something around the screen still presents. */
    @Test
    fun aSheetIsKeptWhereNeitherGetterNamesTheOther() {
        listOf<(Link, Link) -> Unit>(
            { outer, _ -> outer.namesWhatIsOverIt = false },
            { _, inner -> inner.namesItsPresenter = false },
        ).forEach { clearOneGetter ->
            listOf(true, false).forEach { outerHasReturned ->
                val screen = Link()
                val outer = Link()
                val inner = Link()
                val page = outer.page()
                page.put(inner)
                clearOneGetter(outer, inner)
                val host = IosPresentationHost(root = page)
                cleanups.add(0) {
                    outer.over = null
                    inner.under = null
                    host.release(inner)
                }
                // Sheets are kept from the lowest up, so the outer one is in its screen already.
                if (!outerHasReturned) screen.addChildViewController(outer)
                host.keep(inner)
                if (outerHasReturned) {
                    runMainLoop()
                    assertNull(inner.parentViewController, "one getter still names the other")
                    outer.over = null
                    inner.under = null
                    runMainLoop()
                }
                assertTrue(inner.parentViewController === if (outerHasReturned) page else screen)
                host.release(inner)
                assertNull(inner.parentViewController)
            }
        }
    }

    /** Asked for at once, UIKit may ignore it, and nothing else could then end the arrival. */
    @Test
    fun aLowerSheetIsDismissedAlsoWhenTheUpperOneNeverArrives() {
        val stack = StackFixture().run { open(first) }
        val upper = assertNotNull(stack.below.over)
        upper.arriving = true
        val before = dismissals
        dismissWithAllOver(stack.below, animated = true, framesLeft = 1)
        assertEquals(before, dismissals)
        upper.arrivingIsIgnored = true
        runMainLoop()
        assertEquals(before + 1, dismissals)
        stack.dispose()
    }

    /** Asked of the lower one itself, UIKit would take away only the upper one. */
    @Test
    fun aLowerSheetIsDismissedAlsoWhenOnlyItsPresenterStillNamesItAtTheLimit() = listOf(false, true).forEach { covered ->
        dismissals = 0
        val stack = StackFixture().run { open(first, second) }
        val lower = assertNotNull(stack.below.over)
        lower.namesItsPresenter = false
        // As under a full-screen one.
        if (covered) lower.view.removeFromSuperview()
        var ended = 0
        dismissWithAllOver(lower, animated = true, onDismissed = { ended++ }, framesLeft = 1)
        assertEquals(0, ended, "UIKit has not finished with it")
        runMainLoop()
        assertNull(stack.below.over, "it has left")
        assertEquals(1, ended)
        assertEquals(1, dismissals)
        lower.namesItsPresenter = true
        stack.dispose()
    }

    @Test
    fun aSheetThatUIKitNeverDetachesHoldsUpNothingElse() {
        val detach = holdDetachments()
        val stack = StackFixture().run { open(first, second) }
        val newcomer = stack.sheet()
        stack.close()
        listOf(stack.first, stack.second).forEach { it.dispose() }
        assertFalse(newcomer.present(NativeSheetDetent.Large), "UIKit can still detach it")
        detachments.single().framesLeft = 0
        runMainLoop()
        assertEquals(0, detachments.size, "nothing is kept for it")
        assertTrue(newcomer.present(NativeSheetDetent.Large))
        detach.forEach { it() }
        runMainLoop()
        assertEquals(0, detachments.size)
        newcomer.dispose()
    }

    @Test
    fun aDismissalThatNeverEndsIsReported() = runComposeUiTest {
        val stack = StackFixture()
        val host = IosPresentationHost(root = stack.base, isDismissing = { it == stack.below }, isAttachedToWindow = { true })
        var gaveUp = 0
        mainClock.autoAdvance = false
        setContent {
            LaunchedEffect(Unit) {
                presentWithRetry(
                    driver = SheetPresentationDriver(retryBudget = 120),
                    present = { host.controllerOnMyTurn() != null },
                    awaitFrame = host::awaitRetryFrame,
                    onGaveUp = { host.endTurn(); gaveUp++ },
                )
            }
        }
        repeat(1_000) { mainClock.advanceTimeByFrame() }
        assertEquals(0, gaveUp)
        repeat(400) { mainClock.advanceTimeByFrame() }
        assertEquals(1, gaveUp)
        stack.dispose()
    }

    @Test
    fun theCallerOfAnAlertThatCannotReturnHearsOfItOnce() = runComposeUiTest {
        val stack = StackFixture()
        val alert = stack.alert()
        var requests = 0
        mainClock.autoAdvance = false
        setContent {
            NativeAlertPresentation("Upper", null, NativeDialogAction("OK") {}, null, null, { requests++ }, remember { alert })
        }
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertNotNull(stack.below.over)
        hold(stack.base)
        stack.close()
        assertTrue(alert.host in waitingHosts)
        detachments.single().framesLeft = 0
        runMainLoop()
        repeat(200) { mainClock.advanceTimeByFrame() }
        assertEquals(1, requests)
        assertFalse(alert.host in waitingHosts)
    }

    /** The dismissal of the old one has its own limit, which has not passed. */
    @Test
    fun aChangedAlertIsNotReportedWhileUIKitCanStillRemoveTheOldOne() = runComposeUiTest {
        val stack = StackFixture()
        val alert = stack.alert()
        var title by mutableStateOf("Old")
        var requests = 0
        mainClock.autoAdvance = false
        setContent {
            NativeAlertPresentation(title, null, NativeDialogAction("OK") {}, null, null, { requests++ }, remember { alert })
        }
        repeat(3) { mainClock.advanceTimeByFrame() }
        val old = assertNotNull(stack.below.over)
        val held = hold(old)
        title = "New"
        repeat(1_500) { mainClock.advanceTimeByFrame() }
        assertEquals(1, held.size, "it has been asked to leave, and has not left")
        assertEquals(0, requests)
        held.single()()
        runMainLoop()
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertNotSame(old, assertNotNull(stack.below.over), "the new one is up")
        assertEquals(0, requests)
    }

    /** A display can show 120 frames a second or only a few, and none while the app is in the background. */
    @Test
    fun theLimitIsATimeAndNotANumberOfFrames() {
        for (framesPerSecond in listOf(15, 30, 60, 120)) {
            val host = IosPresentationHost(Link(), isDismissing = { true }, isAttachedToWindow = { true })
            val clock = BroadcastFrameClock()
            var hasEnded = false
            val scope = CoroutineScope(Dispatchers.Unconfined + clock)
            scope.launch {
                host.awaitRetryFrame()
                hasEnded = true
            }
            var now = 0L
            fun show(count: Int) = repeat(count) {
                now += 1_000_000_000L / framesPerSecond
                clock.sendFrame(now)
            }
            show(10 * framesPerSecond)
            now += 3_600_000_000_000
            show(9 * framesPerSecond)
            assertFalse(hasEnded, "$framesPerSecond frames a second")
            show(framesPerSecond + 1)
            assertTrue(hasEnded, "$framesPerSecond frames a second")
            scope.cancel()
        }
    }

    @Test
    fun anAlertWaitsNoLongerThanUntilUIKitHasTakenIt() = runComposeUiTest {
        val stack = StackFixture().apply { arrivesSlowly = true }
        val alert = stack.alert()
        mainClock.autoAdvance = false
        setContent {
            NativeAlertPresentation("Slow", null, NativeDialogAction("OK") {}, null, null, {}, remember { alert })
        }
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertTrue(assertNotNull(stack.below.over).arriving)
        assertEquals(waitingBefore, waitingHosts.toList())
        stack.below.over?.arriving = false
        alert.dispose()
        stack.dispose()
    }

    @Test
    fun aScreenPresentsOverAFullScreenOneOnlyIfThatOneCoversIt() {
        val screen = Link()
        val root = Link()
        val cover = Link()
        screen.put(cover)
        val host = IosPresentationHost(
            root = root,
            presentedController = { if (it == root || it == screen) cover else null },
            isAttachedToWindow = { it == cover },
        )
        assertNull(host.topMostPresentableController(), "its view is not in the screen that is covered")
        screen.view.addSubview(root.view)
        assertEquals<UIViewController?>(cover, host.topMostPresentableController())
    }

    /** Asks for [presenter]'s sheet as [NativeSheet] does. */
    @Composable
    private fun Ask(presenter: IosSheetPresenter, retryBudget: Int = 120) = LaunchedEffect(presenter) {
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = retryBudget),
            present = { presenter.present(NativeSheetDetent.Large) },
            awaitFrame = { presenter.presentationHost.awaitRetryFrame(presenter::isTaken) },
            onGaveUp = presenter::presentationGaveUp,
        )
    }

    private fun spec(title: String) = IosNativeAlertSpec(
        title = title, message = null,
        confirmLabel = "OK", confirmStyle = NativeDialogActionStyle.Default, confirmEnabled = true,
        additionalLabel = null, additionalStyle = null, additionalEnabled = null,
        dismissLabel = null, dismissStyle = null, dismissEnabled = null,
    )
}
