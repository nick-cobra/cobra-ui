package cobra.ui

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SheetPresentationDriverTest {

    @Test
    fun anAcceptedFirstAttemptIsPresented() {
        val driver = SheetPresentationDriver(retryBudget = 3)

        assertEquals(SheetPresentationStep.Presented, driver.onAttempt(accepted = true))
    }

    @Test
    fun anAttemptAcceptedOnTheLastPermittedTryIsPresentedNotGivenUp() {
        // The regression this class was extracted for. Spend the whole budget on refusals, then have
        // the platform accept: the answer must be Presented. The first version of this logic reported
        // a dismissal here, so the sheet opened and immediately closed itself.
        val driver = SheetPresentationDriver(retryBudget = 2)
        repeat(2) { assertEquals(SheetPresentationStep.Retry, driver.onAttempt(accepted = false)) }

        assertEquals(SheetPresentationStep.Presented, driver.onAttempt(accepted = true))
    }

    @Test
    fun refusalsRetryExactlyTheBudgetAndThenGiveUp() {
        val budget = 4
        val driver = SheetPresentationDriver(retryBudget = budget)

        repeat(budget) { attempt ->
            assertEquals(
                SheetPresentationStep.Retry,
                driver.onAttempt(accepted = false),
                "attempt $attempt is still within the budget",
            )
        }
        assertEquals(SheetPresentationStep.GaveUp, driver.onAttempt(accepted = false))
        // Still spent — giving up is terminal, not a state it recovers from on the next frame.
        assertEquals(SheetPresentationStep.GaveUp, driver.onAttempt(accepted = false))
    }

    @Test
    fun aZeroBudgetGivesUpOnTheFirstRefusalWithoutRetrying() {
        val driver = SheetPresentationDriver(retryBudget = 0)

        assertEquals(SheetPresentationStep.GaveUp, driver.onAttempt(accepted = false))
    }

    @Test
    fun aNegativeBudgetIsRejected() {
        assertFailsWith<IllegalArgumentException> { SheetPresentationDriver(retryBudget = -1) }
    }

    @Test
    fun theRetryLoopStopsAndWaitsAFrameForEachRefusal() = runTest {
        var attempts = 0
        var framesWaited = 0
        var gaveUp = 0

        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 5),
            // The cap turns a runaway loop into a clean failure. `awaitFrame` below does not actually
            // suspend, so a loop that never terminates would spin without yielding and `runTest`'s
            // timeout could never fire — the suite would hang instead of going red.
            present = { failIfRunaway(++attempts); attempts > 3 },
            awaitFrame = { framesWaited++ },
            onGaveUp = { gaveUp++ },
        )

        assertEquals(4, attempts, "three refusals then an acceptance")
        assertEquals(3, framesWaited, "the loop must yield a frame between attempts, once per refusal")
        assertEquals(0, gaveUp, "an accepted presentation must never report a dismissal")
    }

    @Test
    fun theRetryLoopGivesUpOnceWhenTheBudgetIsSpent() = runTest {
        var attempts = 0
        var framesWaited = 0
        var gaveUp = 0

        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 4),
            present = { failIfRunaway(++attempts); false },
            awaitFrame = { framesWaited++ },
            onGaveUp = { gaveUp++ },
        )

        assertEquals(5, attempts, "the first attempt plus one per retry in the budget")
        assertEquals(4, framesWaited)
        assertEquals(1, gaveUp, "the caller gets its dismissal back exactly once")
    }

    @Test
    fun anImmediatelyAcceptedPresentationNeitherWaitsNorGivesUp() = runTest {
        var framesWaited = 0
        var gaveUp = 0

        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 120),
            present = { failIfRunaway(1); true },
            awaitFrame = { framesWaited++ },
            onGaveUp = { gaveUp++ },
        )

        assertEquals(0, framesWaited)
        assertEquals(0, gaveUp)
    }

    @Test
    fun theDetentMappingIsFullHeightOnlyForLarge() {
        assertTrue(NativeSheetDetent.Large.skipPartiallyExpanded)
        assertTrue(!NativeSheetDetent.Medium.skipPartiallyExpanded)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun disposalWhileWaitingCancelsRetriesWithoutReportingDismissal() = runTest {
        var attempts = 0
        var gaveUp = 0
        val job = launch {
            presentWithRetry(
                driver = SheetPresentationDriver(retryBudget = 120),
                present = { attempts++; false },
                awaitFrame = { awaitCancellation() },
                onGaveUp = { gaveUp++ },
            )
        }
        runCurrent()
        assertEquals(1, attempts)
        job.cancelAndJoin()
        assertEquals(1, attempts)
        assertEquals(0, gaveUp)
    }

    private fun failIfRunaway(attempt: Int) {
        check(attempt <= RUNAWAY_LIMIT) {
            "presentWithRetry made $attempt attempts; it should stop at its budget"
        }
    }

    private companion object {
        const val RUNAWAY_LIMIT = 200
    }
}
