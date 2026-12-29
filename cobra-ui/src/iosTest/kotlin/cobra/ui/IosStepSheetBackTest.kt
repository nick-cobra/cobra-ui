package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIViewController
import platform.UIKit.navigationItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Pushed steps, system Back, the edge swipe and reconciliation. */
@OptIn(ExperimentalForeignApi::class)
class IosStepSheetBackTest {
    private fun pushed(vararg steps: String = arrayOf("lists", "items")) =
        StepSheetFixture(stepState(*steps)).also { it.show() }

    private fun StepSheetFixture.swipeEnabled() = assertNotNull(navigation.interactivePopGestureRecognizer).enabled

    @Test
    fun appendingAStepPushesOneControllerWithNoLeftItemAndItsTitle() {
        val sheet = StepSheetFixture()
        sheet.show()
        val root = sheet.root

        sheet.steps("lists", "items", titles = listOf(null, "Items"))

        assertEquals(2, sheet.controllers.size)
        assertEquals(root, sheet.root)
        assertNull(sheet.top.navigationItem.leftBarButtonItem)
        assertEquals("Items", sheet.top.navigationItem.title)
        assertEquals(listOf<Any>("lists", "items"), sheet.built.map { it.first })
        assertEquals(emptyList(), sheet.events)
    }

    @Test
    fun aChangedTitleReachesTheOpenStepWithoutRebuildingIt() {
        val sheet = pushed()
        val top = sheet.top

        sheet.steps("lists", "items", titles = listOf("Lists", "3 items"))

        assertEquals(top, sheet.top)
        assertEquals("3 items", sheet.top.navigationItem.title)
        assertEquals("Lists", sheet.root.navigationItem.title)
    }

    @Test
    fun systemBackAsksTheCallerOnceAndTheStackWaits() {
        val sheet = pushed()

        sheet.activate(sheet.backActionOf(sheet.top))

        assertEquals(listOf("back"), sheet.events)
        assertEquals(2, sheet.controllers.size, "the caller owns the pop")
        sheet.steps("lists")
        assertEquals(1, sheet.controllers.size)
        assertEquals(listOf("back"), sheet.events)
    }

    @Test
    fun voiceOversEscapeAsksTheCallerOnceAndTheStackWaits() {
        val sheet = pushed()

        assertTrue(sheet.escape())

        assertEquals(listOf("back"), sheet.events)
        assertEquals(2, sheet.controllers.size, "the caller owns the pop")
        sheet.steps("lists")
        assertFalse(sheet.escape(), "the root has no Back")
        assertEquals(listOf("back"), sheet.events)
    }

    @Test
    fun theRootHasNoBackActionAndNoEdgeSwipe() {
        val sheet = StepSheetFixture()
        sheet.show()

        assertFalse(sheet.swipeEnabled())
        sheet.steps("lists", "items")
        assertTrue(sheet.swipeEnabled())
        sheet.steps("lists")
        assertFalse(sheet.swipeEnabled())
    }

    @Test
    fun aCommittedSwipeAsksOnceAndTheCallerRemovesTheTop() {
        val sheet = pushed()
        val root = sheet.root

        sheet.commitSwipe()
        sheet.didShow()

        assertEquals(listOf("back"), sheet.events)
        assertEquals(1, sheet.settlesNeeded)
        sheet.steps("lists")
        sheet.presenter.settlePop()
        assertEquals(listOf(root), sheet.controllers)
        assertEquals(listOf("back"), sheet.events)
    }

    @Test
    fun aCancelledSwipeAsksNobody() {
        val sheet = pushed()
        val top = sheet.top

        sheet.didShow()

        assertEquals(emptyList(), sheet.events)
        assertEquals(0, sheet.settlesNeeded)
        assertEquals(top, sheet.top)
    }

    @Test
    fun theEdgeSwipeCannotBeginWhileTheCallerNeedsBack() {
        val sheet = pushed()

        sheet.change { copy(popGestureEnabled = false) }
        assertFalse(sheet.swipeEnabled())
        sheet.change { copy(popGestureEnabled = true) }
        assertTrue(sheet.swipeEnabled())
    }

    @Test
    fun anUnhonouredSwipeIsRestoredOnceTheCallerHasHadItsTurn() {
        val sheet = pushed()
        val top = sheet.top

        sheet.commitSwipe()
        sheet.presenter.update(sheet.state)
        assertEquals(1, sheet.controllers.size, "an unrelated update must not restore before the caller answers")
        sheet.presenter.settlePop()

        assertEquals(2, sheet.controllers.size)
        assertEquals(top, sheet.top, "the same step returns, with its own state")
        assertEquals(listOf("back"), sheet.events)
        assertEquals(2, sheet.built.size)
        assertTrue(sheet.swipeEnabled())
    }

    @Test
    fun aGuardRaisedDuringASwipeRestoresTheStepWithoutAsking() {
        val sheet = pushed()
        val top = sheet.top
        sheet.change { copy(dismissGuarded = true) }

        sheet.commitSwipe()

        assertEquals(emptyList(), sheet.events)
        assertEquals(top, sheet.top)
    }

    @Test
    fun aStackChangeDuringAnInteractiveSwipeWaitsForTheFingerToLift() {
        val sheet = pushed()
        sheet.driver.interacting = true

        sheet.steps("lists", "items", "date")
        assertEquals(2, sheet.controllers.size)
        sheet.driver.endInteraction()

        assertEquals(3, sheet.controllers.size)
        assertEquals(emptyList(), sheet.events)
    }

    /**
     * The caller changes lists, items and date to [steps] while the finger is down, and then the swipe
     * completes. UIKit reports the shown step before the transition ends, or after it.
     */
    private fun changedDuringASwipe(vararg steps: String, check: StepSheetFixture.(date: UIViewController) -> Unit) =
        assertEach("reported before the end" to true, "reported after the end" to false) { reportsFirst ->
            val sheet = pushed("lists", "items", "date")
            val date = sheet.top
            sheet.driver.interacting = true
            sheet.steps(*steps, titles = steps.toList())
            sheet.navigation.popViewControllerAnimated(false)
            if (reportsFirst) sheet.didShow()
            sheet.driver.endInteraction()
            if (!reportsFirst) sheet.didShow()
            sheet.check(date)
        }

    private fun StepSheetFixture.assertShowsWithoutAsking(vararg steps: String) {
        assertEquals(emptyList(), events)
        assertEquals(0, settlesNeeded)
        assertShows(*steps)
    }

    /** Each controller is the one built for its step. The title alone comes from the position. */
    private fun StepSheetFixture.assertShows(vararg steps: String) {
        assertEquals<List<Any>>(steps.toList(), controllers.map { shown -> built.single { it.second == shown }.first })
        assertEquals(steps.toList(), controllers.map { it.navigationItem.title })
    }

    @Test
    fun aStepTheCallerRemovedDuringTheSwipeIsNotAskedForAgain() =
        changedDuringASwipe("lists", "items") { assertShowsWithoutAsking("lists", "items") }

    @Test
    fun aStepTheCallerReplacedDuringTheSwipeIsNotAskedFor() =
        changedDuringASwipe("lists", "items", "time") { assertShowsWithoutAsking("lists", "items", "time") }

    @Test
    fun aStepTheCallerCoveredDuringTheSwipeReturnsWithItsController() =
        changedDuringASwipe("lists", "items", "date", "note") { date ->
            assertShowsWithoutAsking("lists", "items", "date", "note")
            assertEquals(date, controllers[2], "the swiped step returns with its own state")
        }

    @Test
    fun twoStepsTheCallerRemovedDuringTheSwipeAreNotAskedFor() =
        changedDuringASwipe("lists") { assertShowsWithoutAsking("lists") }

    @Test
    fun aStepStillOnTopAfterAChangeBelowItIsAskedForOnce() =
        changedDuringASwipe("lists", "filter", "date") {
            assertEquals(listOf("back"), events)
            assertEquals(1, settlesNeeded)
            steps("lists", "filter", titles = listOf("lists", "filter"))
            presenter.settlePop()
            assertShows("lists", "filter")
            assertEquals(listOf("back"), events)
        }

    @Test
    fun popReplaceAndPushNeverReportAUserPop() {
        val sheet = pushed("lists", "items", "date")
        val root = sheet.root
        val date = sheet.top

        sheet.steps("lists", "filter", "date")
        assertEquals(root, sheet.root)
        assertEquals(date, sheet.top, "replacing below the top keeps the visible step")
        sheet.didShow()
        sheet.steps("lists", "filter", "time")
        sheet.didShow()
        sheet.steps("lists")
        sheet.didShow()
        sheet.steps("home")
        sheet.didShow()

        assertEquals(emptyList(), sheet.events)
        assertEquals(0, sheet.settlesNeeded)
        assertNull(sheet.root.navigationItem.leftBarButtonItem?.customView)
        assertNotNull(sheet.root.navigationItem.leftBarButtonItem, "a replaced root takes over the close item")
    }

    @Test
    fun anEmptyStackIsRejected() {
        val sheet = pushed()

        kotlin.test.assertFailsWith<IllegalArgumentException> { sheet.steps() }
    }

    @Test
    fun retiredPresentationsCallNothing() {
        val sheet = pushed()
        val first = sheet.navigation
        val back = sheet.backActionOf(sheet.top)
        sheet.change { copy(presentation = NativeStepPresentation.FullScreen) }
        sheet.driver.completeDismissals()
        sheet.presenter.present()

        sheet.activate(back)
        first.popViewControllerAnimated(false)
        sheet.didShow(first)

        assertEquals(emptyList(), sheet.events)
        assertEquals(2, sheet.controllers.size)
    }
}
