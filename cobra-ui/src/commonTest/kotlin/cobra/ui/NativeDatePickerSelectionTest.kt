package cobra.ui

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class NativeDatePickerSelectionTest {

    @Test
    fun blankInitialValueHasNoCommittableSelection() {
        assertNull(initialNativeDateSelection(initial = null, bounds = null) { true })
    }

    @Test
    fun oneSidedLimitsBecomeExplicitFinitePickerBounds() {
        val earliest = LocalDate(2026, 9, 13)
        val latest = LocalDate(2026, 9, 20)

        assertEquals(earliest, finiteNativeDateBounds(earliest, null)?.start)
        assertEquals(LocalDate(9999, 12, 31), finiteNativeDateBounds(earliest, null)?.endInclusive)
        assertEquals(LocalDate(1, 1, 1), finiteNativeDateBounds(null, latest)?.start)
        assertEquals(latest, finiteNativeDateBounds(null, latest)?.endInclusive)
        assertEquals(null, finiteNativeDateBounds(null, null))
    }

    @Test
    fun selectableCandidateIsPreservedInsideInclusiveBounds() {
        val bounds = LocalDate(2026, 9, 18)..LocalDate(2026, 9, 21)

        assertEquals(
            LocalDate(2026, 9, 18),
            reconcileNativeDateSelection(LocalDate(2026, 9, 18), bounds) { true },
        )
        assertEquals(
            LocalDate(2026, 9, 21),
            reconcileNativeDateSelection(LocalDate(2026, 9, 21), bounds) { true },
        )
    }

    @Test
    fun candidateIsClampedBeforeItsPredicateIsEvaluated() {
        val bounds = LocalDate(2026, 9, 18)..LocalDate(2026, 9, 21)

        assertEquals(
            LocalDate(2026, 9, 18),
            reconcileNativeDateSelection(LocalDate(2026, 9, 1), bounds) { true },
        )
        assertEquals(
            LocalDate(2026, 9, 21),
            reconcileNativeDateSelection(LocalDate(2026, 10, 1), bounds) { true },
        )
    }

    @Test
    fun equallyNearSelectableDatesChooseTheEarlierDay() {
        val bounds = LocalDate(2026, 9, 18)..LocalDate(2026, 9, 22)

        assertEquals(
            LocalDate(2026, 9, 19),
            reconcileNativeDateSelection(LocalDate(2026, 9, 20), bounds) {
                it == LocalDate(2026, 9, 19) || it == LocalDate(2026, 9, 21)
            },
        )
    }

    @Test
    fun reconciliationSearchesOnlyTheAvailableSideAtABoundary() {
        val bounds = LocalDate(2026, 9, 18)..LocalDate(2026, 9, 21)

        assertEquals(
            LocalDate(2026, 9, 20),
            reconcileNativeDateSelection(LocalDate(2026, 9, 18), bounds) {
                it == LocalDate(2026, 9, 20)
            },
        )
    }

    @Test
    fun noSelectableDateProducesNoCommittableCandidate() {
        val bounds = LocalDate(2026, 9, 18)..LocalDate(2026, 9, 21)

        assertNull(
            reconcileNativeDateSelection(LocalDate(2026, 9, 20), bounds) { false },
        )
    }

    @Test
    fun rejectedCandidateRequiresTheTicketsFiniteSearchDomain() {
        assertFailsWith<IllegalArgumentException> {
            reconcileNativeDateSelection(LocalDate(2026, 9, 20), bounds = null) { false }
        }
    }
}
