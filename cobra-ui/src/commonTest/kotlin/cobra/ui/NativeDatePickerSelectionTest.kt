package cobra.ui

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun rejectedCandidateIsUncommittableWithASinglePredicateEvaluation() {
        val bounds = finiteNativeDateBounds(LocalDate(2026, 1, 1), null)
        var calls = 0

        assertNull(
            reconcileNativeDateSelection(LocalDate(2026, 1, 15), bounds) {
                calls++
                false
            },
        )
        assertEquals(1, calls, "rejected date must not walk an open-ended range on the UI thread")
    }

    @Test
    fun rejectedCandidateWithoutBoundsReturnsNullInsteadOfThrowing() {
        assertNull(
            reconcileNativeDateSelection(LocalDate(2026, 9, 20), bounds = null) { false },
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
    fun limitsInTheWrongOrderAllowNoDay() {
        val bounds = finiteNativeDateBounds(LocalDate(2026, 12, 20), LocalDate(2026, 12, 10))
        var calls = 0

        for (day in listOf(5, 15, 25).map { LocalDate(2026, 12, it) }) {
            assertNull(
                reconcileNativeDateSelection(day, bounds) {
                    calls++
                    true
                },
            )
            assertEquals(day, clampNativeDateCandidate(day, bounds))
        }
        assertEquals(0, calls, "no day is worth asking about")
    }

    @Test
    fun equalLimitsAllowThatOneDay() {
        val only = LocalDate(2026, 12, 10)
        val bounds = finiteNativeDateBounds(only, only)

        for (day in listOf(5, 10, 15).map { LocalDate(2026, 12, it) }) {
            assertEquals(only, reconcileNativeDateSelection(day, bounds) { true })
            assertEquals(only, clampNativeDateCandidate(day, bounds))
        }
        assertNull(reconcileNativeDateSelection(only, bounds) { false })
    }
}
