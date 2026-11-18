package cobra.ui

import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativePickerCalendarConversionTest {

    @Test
    fun datePickerExpandsOnlyForAccessibilityTextSizes() {
        assertEquals(
            NativeSheetDetent.Medium,
            nativeDatePickerDetent(usesAccessibilityTextLayout = false),
        )
        assertEquals(
            NativeSheetDetent.Large,
            nativeDatePickerDetent(usesAccessibilityTextLayout = true),
        )
        assertEquals(330.dp, nativeDatePickerHeight(usesAccessibilityTextLayout = false))
        assertEquals(450.dp, nativeDatePickerHeight(usesAccessibilityTextLayout = true))
    }

    @Test
    fun calendarDatesRoundTripByComponentsAcrossDstBoundaryDays() {
        listOf(
            LocalDate(1, 1, 1),
            LocalDate(2026, 4, 5),
            LocalDate(2026, 10, 4),
            LocalDate(2026, 12, 31),
            LocalDate(9999, 12, 31),
        ).forEach { date ->
            assertEquals(date, date.toNativePickerNSDate().toNativePickerLocalDate())
        }
    }

    @Test
    fun wallClockTimesRoundTripWithoutApplyingAnInstantOffset() {
        listOf(
            LocalTime(0, 5),
            LocalTime(12, 30),
            LocalTime(23, 55),
        ).forEach { time ->
            assertEquals(time, time.toNativePickerNSDate().toNativePickerLocalTime())
        }
    }

    @Test
    fun presentationChangesCommitExactlyOnceAndIgnoreWorkAfterDismissal() {
        val state = NativePickerPresentationState(candidate = "opening", pending = "opening")

        state.update(candidate = "changed", pending = "changed")
        assertEquals("changed", state.commit())
        assertNull(state.commit())

        val dismissed = NativePickerPresentationState(candidate = "opening", pending = "opening")
        dismissed.update(candidate = "changed", pending = "changed")
        dismissed.dismiss()
        dismissed.update(candidate = "too late", pending = "too late")

        assertNull(dismissed.commit())
        assertEquals("changed", dismissed.candidate)
        assertFalse(dismissed.canCommit)
    }

    @Test
    fun presentationKeepsItsIdentityWhileCurrentInputsReplaceThePendingValue() {
        val state = NativePickerPresentationState(
            candidate = LocalDate(2026, 9, 13),
            pending = LocalDate(2026, 9, 13),
        )

        state.update(
            candidate = LocalDate(2026, 9, 14),
            pending = LocalDate(2026, 9, 14),
        )

        assertTrue(state.canCommit)
        assertEquals(LocalDate(2026, 9, 14), state.commit())
    }
}
