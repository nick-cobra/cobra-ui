package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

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
 * [environment] supplies the caller's live themed sheet root and feature owners, by default the ones around this call. Android retains
 * Material's year navigation range; iOS uses [bounds] for its native inclusive minimum and maximum.
 * [bounds] that start after they end allow no day: nothing can be confirmed, and the caller should say why.
 * Supply [clearActionLabel] and [onClear] together for the caller's optional clear action. One without the
 * other is ignored.
 */
@Composable
public expect fun NativeDatePickerSheet(
    title: String,
    initial: LocalDate?,
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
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
 * [onPicked] returns whole minutes: seconds and smaller parts of [initial] are dropped.
 */
@Composable
public expect fun NativeTimePickerSheet(
    title: String,
    initial: LocalTime,
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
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
 * The [NativeTimePickerSheet] control and confirm action in the current composition. [onPicked] returns
 * whole minutes and runs at most once for as long as this call remains composed.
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
 *
 * Limits in the wrong order are returned as given. A picker then allows no day, so tell the user why.
 */
public fun finiteNativeDateBounds(
    earliest: LocalDate?,
    latest: LocalDate?,
): ClosedRange<LocalDate>? = when {
    earliest == null && latest == null -> null
    else -> (earliest ?: NativePickerDateFloor)..(latest ?: NativePickerDateCeiling)
}

/**
 * Validates a calendar candidate against inclusive bounds and [selectable].
 *
 * Out-of-bounds candidates are clamped to [bounds] before evaluating [selectable]. A rejected
 * candidate returns null so Done/Confirm remains disabled rather than walking an unbounded domain
 * or throwing from a platform callback. Empty bounds allow no day, so [selectable] is not asked.
 */
internal fun reconcileNativeDateSelection(
    candidate: LocalDate,
    bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
): LocalDate? {
    if (bounds?.isEmpty() == true) return null

    val clamped = clampNativeDateCandidate(candidate, bounds)
    return clamped.takeIf(selectable)
}

/** A blank owner value remains blank until the user explicitly selects a calendar day. */
internal fun initialNativeDateSelection(
    initial: LocalDate?,
    bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
): LocalDate? = initial?.let { reconcileNativeDateSelection(it, bounds, selectable) }

/** Empty bounds have no nearest limit, so they leave [candidate] as it is. */
internal fun clampNativeDateCandidate(
    candidate: LocalDate,
    bounds: ClosedRange<LocalDate>?,
): LocalDate = when {
    bounds == null || bounds.isEmpty() -> candidate
    candidate < bounds.start -> bounds.start
    candidate > bounds.endInclusive -> bounds.endInclusive
    else -> candidate
}
