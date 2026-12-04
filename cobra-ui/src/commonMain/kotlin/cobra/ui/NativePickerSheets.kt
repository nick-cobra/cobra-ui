package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus

private const val NATIVE_PICKER_CEILING_YEAR = 9999
private const val LAST_MONTH_OF_YEAR = 12
private const val LAST_DAY_OF_YEAR = 31
private val NativePickerDateFloor = LocalDate(1, 1, 1)
private val NativePickerDateCeiling = LocalDate(
    NATIVE_PICKER_CEILING_YEAR,
    LAST_MONTH_OF_YEAR,
    LAST_DAY_OF_YEAR,
)

/** Caller-owned action labels; the library does not choose a language or product resource. */
public data class NativePickerLabels(
    public val confirm: String,
    public val cancel: String,
    public val done: String,
)

/**
 * Platform picker surfaces. The caller remains the value authority: these own only the pending value
 * shown while the surface is open, and report either one confirmed value or a dismissal.
 * [environment] supplies the caller's live themed sheet root and feature owners. Android retains
 * Material's year navigation range; iOS uses [bounds] for its native inclusive minimum and maximum.
 * Supply [clearActionLabel] and [onClear] together for the caller's optional clear action.
 */
@Composable
public expect fun NativeDatePickerSheet(
    title: String,
    initial: LocalDate?,
    environment: NativePresentationEnvironment,
    labels: NativePickerLabels,
    bounds: ClosedRange<LocalDate>? = null,
    yearRange: IntRange? = null,
    selectable: (LocalDate) -> Boolean = { true },
    clearActionLabel: String? = null,
    onClear: (() -> Unit)? = null,
    onPicked: (LocalDate) -> Unit,
    onDismissRequest: () -> Unit,
)

/**
 * Material time input on Android and system wheels inside a native sheet on iOS.
 * [androidUses24HourClock] preserves an Android caller's live clock override; absent an override,
 * Android observes the device preference on resume. UIKit wheels follow the device's own setting.
 */
@Composable
public expect fun NativeTimePickerSheet(
    title: String,
    initial: LocalTime,
    environment: NativePresentationEnvironment,
    labels: NativePickerLabels,
    androidUses24HourClock: Boolean? = null,
    onPicked: (LocalTime) -> Unit,
    onDismissRequest: () -> Unit,
)

/**
 * The [NativeDatePickerSheet] control with its confirm and optional clear actions in the current
 * composition, for a host that already owns a presentation, such as a [NativeStepSheet] step. It
 * presents nothing and has no cancel action: the host dismisses or removes it.
 *
 * Parameters mean what they mean on the sheet picker. [onPicked] or [onClear] runs at most once for
 * as long as this call remains composed, and leaving composition reports nothing.
 */
@Composable
public expect fun NativeDatePickerContent(
    initial: LocalDate?,
    labels: NativePickerLabels,
    bounds: ClosedRange<LocalDate>? = null,
    yearRange: IntRange? = null,
    selectable: (LocalDate) -> Boolean = { true },
    clearActionLabel: String? = null,
    onClear: (() -> Unit)? = null,
    onPicked: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
)

/**
 * The [NativeTimePickerSheet] control and confirm action in the current composition. [onPicked] runs
 * at most once for as long as this call remains composed.
 */
@Composable
public expect fun NativeTimePickerContent(
    initial: LocalTime,
    labels: NativePickerLabels,
    androidUses24HourClock: Boolean? = null,
    onPicked: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
)

/**
 * Adapts independent form limits to the seam's finite range without dropping a lone minimum or maximum.
 * The explicit ISO calendar floor/ceiling are supported by both platform pickers and keep restrictive
 * predicate reconciliation finite.
 */
public fun finiteNativeDateBounds(
    earliest: LocalDate?,
    latest: LocalDate?,
): ClosedRange<LocalDate>? = when {
    earliest == null && latest == null -> null
    else -> (earliest ?: NativePickerDateFloor)..(latest ?: NativePickerDateCeiling)
}

/**
 * Reconciles a calendar candidate with a predicate UIKit cannot represent.
 *
 * Bounds are inclusive. Equal-distance ties deliberately prefer the earlier day. A rejected candidate
 * needs a finite domain; otherwise proving that no selectable day exists would require an unbounded
 * search.
 */
internal fun reconcileNativeDateSelection(
    candidate: LocalDate,
    bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
): LocalDate? {
    if (bounds != null) {
        require(bounds.start <= bounds.endInclusive) { "Date picker bounds must not be inverted" }
    }

    val clamped = clampNativeDateCandidate(candidate, bounds)
    if (selectable(clamped)) return clamped

    val finiteBounds = requireNotNull(bounds) {
        "A restrictive date predicate requires finite bounds"
    }
    return nearestSelectableNativeDate(clamped, finiteBounds, selectable)
}

/** A blank owner value remains blank until the user explicitly selects a calendar day. */
internal fun initialNativeDateSelection(
    initial: LocalDate?,
    bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
): LocalDate? = initial?.let { reconcileNativeDateSelection(it, bounds, selectable) }

private fun clampNativeDateCandidate(
    candidate: LocalDate,
    bounds: ClosedRange<LocalDate>?,
): LocalDate = when {
    bounds == null -> candidate
    candidate < bounds.start -> bounds.start
    candidate > bounds.endInclusive -> bounds.endInclusive
    else -> candidate
}

private fun nearestSelectableNativeDate(
    candidate: LocalDate,
    bounds: ClosedRange<LocalDate>,
    selectable: (LocalDate) -> Boolean,
): LocalDate? {
    var earlier = candidate
    var later = candidate
    var result: LocalDate? = null
    while (result == null && (earlier > bounds.start || later < bounds.endInclusive)) {
        if (earlier > bounds.start) {
            earlier = earlier.minus(1, DateTimeUnit.DAY)
            if (selectable(earlier)) result = earlier
        }
        if (result == null && later < bounds.endInclusive) {
            later = later.plus(1, DateTimeUnit.DAY)
            if (selectable(later)) result = later
        }
    }
    return result
}
