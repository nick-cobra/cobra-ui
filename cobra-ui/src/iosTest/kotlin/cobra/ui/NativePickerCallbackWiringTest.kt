package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import platform.UIKit.UIDatePicker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalForeignApi::class)
class NativePickerCallbackWiringTest {

    @Test
    fun retainedNativeTargetUpdatesTheReseededPickerSession() {
        val opening = LocalDate(2026, 9, 13)
        val reseeded = LocalDate(2026, 10, 4)
        val changed = LocalDate(2026, 10, 5)
        val firstPicks = mutableListOf<LocalDate>()
        val latestPicks = mutableListOf<LocalDate>()
        val session = NativePickerSession(
            candidate = opening,
            pending = opening,
            candidateFromPicker = { it.date.toNativePickerLocalDate() },
            reconcile = { it },
            writePendingToPicker = { picker, pending ->
                picker.setDate(pending.toNativePickerNSDate(), false)
            },
            onPicked = firstPicks::add,
            onDismissRequest = {},
        )
        val retainedTarget = session.changeTarget
        val picker = UIDatePicker().apply { setDate(changed.toNativePickerNSDate(), false) }

        session.reseed(candidate = reseeded, pending = reseeded)
        session.updateCallbacks(onPicked = latestPicks::add, onDismissRequest = {})
        retainedTarget.pickerChanged(picker)
        session.commit()

        assertEquals(changed, session.presentation.candidate)
        assertEquals(emptyList(), firstPicks)
        assertEquals(listOf(changed), latestPicks)
        assertEquals(retainedTarget, session.changeTarget)
    }

    @Test
    fun dateWiringRejectsDisallowedDayAndCommitsOnceWhenValid() {
        val opening = LocalDate(2026, 9, 13)
        val allowed = LocalDate(2026, 9, 14)
        val disallowed = LocalDate(2026, 9, 15)
        val presentation = NativePickerPresentationState(candidate = opening, pending = opening)
        val firstPicks = mutableListOf<LocalDate>()
        val latestPicks = mutableListOf<LocalDate>()
        val picker = UIDatePicker().apply { setDate(disallowed.toNativePickerNSDate(), false) }
        val wiring = NativePickerCallbackWiring(
            presentation = presentation,
            candidateFromPicker = { it.date.toNativePickerLocalDate() },
            reconcile = { candidate ->
                reconcileNativeDateSelection(candidate, bounds = null) {
                    it == allowed
                }
            },
            writePendingToPicker = { nativePicker, pending ->
                nativePicker.setDate(pending.toNativePickerNSDate(), false)
            },
            onPicked = firstPicks::add,
            onDismissRequest = {},
        )

        wiring.updateCallbacks(onPicked = latestPicks::add, onDismissRequest = {})
        wiring.changeTarget.pickerChanged(picker)
        assertEquals(disallowed, presentation.candidate)
        assertNull(presentation.pending)
        assertFalse(presentation.canCommit)
        wiring.commit()
        assertEquals(emptyList(), latestPicks)

        picker.setDate(allowed.toNativePickerNSDate(), false)
        wiring.changeTarget.pickerChanged(picker)
        wiring.commit()
        wiring.commit()

        assertEquals(allowed, presentation.candidate)
        assertEquals(emptyList(), firstPicks)
        assertEquals(listOf(allowed), latestPicks)
        assertFalse(presentation.canCommit)
    }

    @Test
    fun timeWiringDismissesWithoutPickAndRejectsLaterNativeChanges() {
        val opening = LocalTime(18, 0)
        val changed = LocalTime(19, 30)
        val presentation = NativePickerPresentationState(candidate = opening, pending = opening)
        val picks = mutableListOf<LocalTime>()
        var firstDismissals = 0
        var latestDismissals = 0
        val picker = UIDatePicker().apply { setDate(changed.toNativePickerNSDate(), false) }
        val wiring = NativePickerCallbackWiring(
            presentation = presentation,
            candidateFromPicker = { it.date.toNativePickerLocalTime() },
            reconcile = { it },
            writePendingToPicker = { nativePicker, pending ->
                nativePicker.setDate(pending.toNativePickerNSDate(), false)
            },
            onPicked = picks::add,
            onDismissRequest = { firstDismissals += 1 },
        )

        wiring.updateCallbacks(
            onPicked = picks::add,
            onDismissRequest = { latestDismissals += 1 },
        )
        wiring.dismiss()
        wiring.dismiss()
        wiring.changeTarget.pickerChanged(picker)
        wiring.commit()

        assertEquals(opening, presentation.candidate)
        assertNull(presentation.commit())
        assertEquals(emptyList(), picks)
        assertEquals(0, firstDismissals)
        assertEquals(1, latestDismissals)
    }

    @Test
    fun dateWiringLeavesNoCommitWhenTheFiniteDomainHasNoValidDay() {
        val opening = LocalDate(2026, 9, 13)
        val presentation = NativePickerPresentationState(candidate = opening, pending = opening)
        val picks = mutableListOf<LocalDate>()
        val picker = UIDatePicker().apply { setDate(LocalDate(2026, 9, 14).toNativePickerNSDate(), false) }
        val wiring = NativePickerCallbackWiring(
            presentation = presentation,
            candidateFromPicker = { it.date.toNativePickerLocalDate() },
            reconcile = { candidate ->
                reconcileNativeDateSelection(candidate, opening..LocalDate(2026, 9, 14)) { false }
            },
            writePendingToPicker = { nativePicker, pending ->
                nativePicker.setDate(pending.toNativePickerNSDate(), false)
            },
            onPicked = picks::add,
            onDismissRequest = {},
        )

        wiring.changeTarget.pickerChanged(picker)
        wiring.commit()

        assertEquals(LocalDate(2026, 9, 14), presentation.candidate)
        assertFalse(presentation.canCommit)
        assertEquals(emptyList(), picks)
    }
}
