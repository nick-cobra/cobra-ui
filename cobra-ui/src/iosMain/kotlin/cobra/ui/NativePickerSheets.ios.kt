package cobra.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitHour
import platform.Foundation.NSCalendarUnitMinute
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSOrderedAscending
import platform.Foundation.NSTimeZone
import platform.Foundation.compare
import platform.Foundation.defaultTimeZone
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMT
import platform.Foundation.timeZoneForSecondsFromGMT
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIDatePicker
import platform.UIKit.UIDatePickerMode
import platform.UIKit.UIDatePickerStyle
import platform.darwin.NSObject
import platform.objc.sel_registerName
import kotlin.time.Clock

private const val PICKER_CHANGED_SELECTOR = "pickerChanged:"
private const val DATE_NOON_HOUR = 12L
private const val TIME_REFERENCE_YEAR = 2001L
private val TimePickerHeight = 220.dp

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
public actual fun NativeDatePickerSheet(
    title: String,
    initial: LocalDate?,
    environment: NativePresentationEnvironment,
    labels: NativePickerLabels,
    bounds: ClosedRange<LocalDate>?,
    yearRange: IntRange?,
    selectable: (LocalDate) -> Boolean,
    clearActionLabel: String?,
    onClear: (() -> Unit)?,
    onPicked: (LocalDate) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val usesAccessibilityTextLayout = rememberNativePickerAccessibilityLayout()
    val sheetDetent = nativeDatePickerDetent(usesAccessibilityTextLayout)
    val hasClearAction = clearActionLabel != null && onClear != null
    val minimum = currentNativePickerWindow()?.let { nativeDatePickerMinimum(it, hasClearAction) }
    val session = rememberNativeDateSession(initial, bounds, selectable, onPicked, onDismissRequest)

    NativePickerContainer(
        title = title,
        environment = environment,
        labels = labels,
        canCommit = session.canCommit(bounds, selectable),
        clearActionLabel = clearActionLabel,
        onClear = onClear,
        onCommit = session::commit,
        onDismissRequest = session::dismiss,
        detent = sheetDetent,
        minimum = minimum,
    ) {
        NativeDateControl(session, bounds, nativeDatePickerHeight(usesAccessibilityTextLayout))
    }
}

/** The pending selection and bounds rules shared by the sheet and the embeddable content. */
@OptIn(ExperimentalForeignApi::class)
@Composable
private fun rememberNativeDateSession(
    initial: LocalDate?,
    bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
    onPicked: (LocalDate) -> Unit,
    onDismissRequest: () -> Unit,
): NativePickerSession<LocalDate> {
    val openingCandidate = remember(initial) {
        initial ?: Clock.System.now()
            .toLocalDateTime(TimeZone.currentSystemDefault())
            .date
    }
    val openingSelection = remember(initial, bounds, selectable) {
        initialNativeDateSelection(initial, bounds, selectable)
    }
    val session = remember {
        NativePickerSession(
            candidate = openingCandidate,
            pending = openingSelection,
            candidateFromPicker = UIDatePicker::nativePickerLocalDate,
            reconcile = { candidate -> reconcileNativeDateSelection(candidate, bounds, selectable) },
            writePendingToPicker = { picker, pending ->
                picker.setDate(pending.toNativePickerNSDate(picker.nativePickerTimeZone()), animated = true)
            },
            onPicked = onPicked,
            onDismissRequest = onDismissRequest,
        )
    }
    var lastInitial by remember { mutableStateOf(initial) }
    LaunchedEffect(initial) {
        if (initial != lastInitial) {
            lastInitial = initial
            val reconciled = initialNativeDateSelection(initial, bounds, selectable)
            session.reseed(reconciled ?: initial ?: session.presentation.candidate, reconciled)
        }
    }
    // A selection outside the limits goes to the nearest one. One the rule refuses stays, but cannot be confirmed.
    val nearest = session.presentation.selection?.let { clampNativeDateCandidate(it, bounds) }
    // The effect applies the answer this composition read. If it asked again, an answer that changed and changed
    // back before the next composition would leave the two disagreeing, with no key to run the effect again.
    val committable = nearest?.let { reconcileNativeDateSelection(it, bounds, selectable) }
    LaunchedEffect(bounds, selectable, nearest, committable, session.presentation.pending) {
        val selection = session.presentation.selection?.let { clampNativeDateCandidate(it, bounds) }
        if (nearest != null && nearest == selection) session.presentation.update(nearest, committable, nearest)
    }
    SideEffect {
        session.updateCallbacks(
            candidateFromPicker = UIDatePicker::nativePickerLocalDate,
            reconcile = { candidate -> reconcileNativeDateSelection(candidate, bounds, selectable) },
            writePendingToPicker = { picker, pending ->
                picker.setDate(pending.toNativePickerNSDate(picker.nativePickerTimeZone()), animated = true)
            },
            onPicked = onPicked,
            onDismissRequest = onDismissRequest,
        )
    }

    return session
}

/** Whether Done is offered under the limits and rule of the current composition. */
private fun NativePickerSession<LocalDate>.canCommit(
    bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
): Boolean = presentation.canCommit &&
    presentation.pending?.let { reconcileNativeDateSelection(it, bounds, selectable) == it } == true

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun NativeDateControl(
    session: NativePickerSession<LocalDate>,
    bounds: ClosedRange<LocalDate>?,
    height: Dp,
) {
    UIKitView(
        modifier = Modifier.fillMaxWidth().height(height),
        properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
        factory = {
            UIDatePicker().apply {
                // The calendar stays UIKit's own, so the week start and calendar system are the person's.
                timeZone = nativeDatePickerTimeZone()
                datePickerMode = UIDatePickerMode.UIDatePickerModeDate
                preferredDatePickerStyle = UIDatePickerStyle.UIDatePickerStyleInline
                addTarget(
                    target = session.changeTarget,
                    action = sel_registerName(PICKER_CHANGED_SELECTOR),
                    forControlEvents = UIControlEventValueChanged,
                )
            }
        },
        update = { picker ->
            val zone = picker.nativePickerTimeZone()
            // UIKit cannot show an empty range, so every day can then be tapped and Done stays disabled.
            val limits = bounds?.takeUnless { it.isEmpty() }
            val first = limits?.start?.toNativePickerNSDate(zone)
            // UIKit ends the app when the first day is later than the last one, even between these assignments.
            // So a last day that is earlier than the new first day goes before the new first day comes.
            if (first != null && picker.maximumDate?.compare(first) == NSOrderedAscending) picker.maximumDate = null
            picker.minimumDate = first
            picker.maximumDate = limits?.endInclusive?.toNativePickerNSDate(zone)
            session.presentation.selection?.let { selection ->
                if (picker.nativePickerLocalDate() != selection) {
                    picker.setDate(selection.toNativePickerNSDate(zone), animated = false)
                }
            }
        },
    )
}

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
public actual fun NativeTimePickerSheet(
    title: String,
    initial: LocalTime,
    environment: NativePresentationEnvironment,
    labels: NativePickerLabels,
    androidUses24HourClock: Boolean?,
    onPicked: (LocalTime) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val session = rememberNativeTimeSession(initial, onPicked, onDismissRequest)

    NativePickerContainer(
        title = title,
        environment = environment,
        labels = labels,
        canCommit = session.presentation.canCommit,
        onCommit = session::commit,
        onDismissRequest = session::dismiss,
    ) {
        NativeTimeControl(session, initial)
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun rememberNativeTimeSession(
    initial: LocalTime,
    onPicked: (LocalTime) -> Unit,
    onDismissRequest: () -> Unit,
): NativePickerSession<LocalTime> {
    // The wheels show no smaller unit than a minute, so Done must not return one.
    val shown = LocalTime(initial.hour, initial.minute)
    val session = remember {
        NativePickerSession(
            candidate = shown,
            pending = shown,
            candidateFromPicker = { picker -> picker.date.toNativePickerLocalTime() },
            reconcile = { candidate -> candidate },
            writePendingToPicker = { picker, pending ->
                picker.setDate(pending.toNativePickerNSDate(), animated = false)
            },
            onPicked = onPicked,
            onDismissRequest = onDismissRequest,
        )
    }
    LaunchedEffect(initial) { session.reseed(shown, shown) }
    SideEffect {
        session.updateCallbacks(
            candidateFromPicker = { picker -> picker.date.toNativePickerLocalTime() },
            reconcile = { candidate -> candidate },
            writePendingToPicker = { picker, pending ->
                picker.setDate(pending.toNativePickerNSDate(), animated = false)
            },
            onPicked = onPicked,
            onDismissRequest = onDismissRequest,
        )
    }

    return session
}

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun NativeTimeControl(session: NativePickerSession<LocalTime>, initial: LocalTime) {
    UIKitView(
        modifier = Modifier.fillMaxWidth().height(TimePickerHeight),
        properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
        factory = {
            UIDatePicker().apply {
                datePickerMode = UIDatePickerMode.UIDatePickerModeTime
                preferredDatePickerStyle = UIDatePickerStyle.UIDatePickerStyleWheels
                setDate(initial.toNativePickerNSDate(), animated = false)
                addTarget(
                    target = session.changeTarget,
                    action = sel_registerName(PICKER_CHANGED_SELECTOR),
                    forControlEvents = UIControlEventValueChanged,
                )
            }
        },
        update = { picker ->
            val pending = session.presentation.pending
            if (pending != null && picker.date.toNativePickerLocalTime() != pending) {
                picker.setDate(pending.toNativePickerNSDate(), animated = false)
            }
        },
    )
}

/** The inline calendar and its actions, laid out in the host's own composition. */
@Composable
public actual fun NativeDatePickerContent(
    initial: LocalDate?,
    labels: NativePickerLabels,
    bounds: ClosedRange<LocalDate>?,
    yearRange: IntRange?,
    selectable: (LocalDate) -> Boolean,
    clearActionLabel: String?,
    onClear: (() -> Unit)?,
    onPicked: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    IosDatePickerContent(initial, labels, bounds, selectable, clearActionLabel, onClear, onPicked, modifier) {
            session, height ->
        NativeDateControl(session, bounds, height)
    }
}

/** The content without its UIKit view, which only a real iOS host can display. */
@Composable
internal fun IosDatePickerContent(
    initial: LocalDate?,
    labels: NativePickerLabels,
    bounds: ClosedRange<LocalDate>? = null,
    selectable: (LocalDate) -> Boolean = { true },
    clearActionLabel: String? = null,
    onClear: (() -> Unit)? = null,
    onPicked: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    control: @Composable (NativePickerSession<LocalDate>, Dp) -> Unit,
) {
    val usesAccessibilityTextLayout = rememberNativePickerAccessibilityLayout()
    // There is no cancel action here, so the session's dismissal only closes it to further input.
    val session = rememberNativeDateSession(initial, bounds, selectable, onPicked, onDismissRequest = {})
    NativePickerColumn(modifier) {
        NativePickerContentActions(
            clearActionLabel = clearActionLabel,
            onClear = onClear?.let { clear -> { if (session.presentation.dismiss()) clear() } },
            clearEnabled = session.presentation.acceptsChanges,
            doneLabel = labels.done,
            canCommit = session.canCommit(bounds, selectable),
            onCommit = session::commit,
        )
        control(session, nativeDatePickerHeight(usesAccessibilityTextLayout))
    }
}

/** The system wheels and their confirm action; UIKit follows the device's own clock setting. */
@Composable
public actual fun NativeTimePickerContent(
    initial: LocalTime,
    labels: NativePickerLabels,
    androidUses24HourClock: Boolean?,
    onPicked: (LocalTime) -> Unit,
    modifier: Modifier,
) {
    IosTimePickerContent(initial, labels, onPicked, modifier) { session -> NativeTimeControl(session, initial) }
}

@Composable
internal fun IosTimePickerContent(
    initial: LocalTime,
    labels: NativePickerLabels,
    onPicked: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    control: @Composable (NativePickerSession<LocalTime>) -> Unit,
) {
    val session = rememberNativeTimeSession(initial, onPicked, onDismissRequest = {})
    NativePickerColumn(modifier) {
        NativePickerContentActions(
            doneLabel = labels.done,
            canCommit = session.presentation.canCommit,
            onCommit = session::commit,
        )
        control(session)
    }
}

@Composable
private fun NativePickerColumn(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Actions at both edges, and an action that has a line to itself at the end. */
private object NativePickerActionsArrangement : Arrangement.Horizontal {
    override val spacing = 8.dp

    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        layoutDirection: LayoutDirection,
        outPositions: IntArray,
    ) {
        val arrangement = if (sizes.size == 1) Arrangement.End else Arrangement.SpaceBetween
        with(arrangement) { arrange(totalSize, sizes, layoutDirection, outPositions) }
    }
}

/** The actions side by side, or below each other when they do not fit. */
@Composable
private fun NativePickerContentActions(
    doneLabel: String,
    canCommit: Boolean,
    onCommit: () -> Unit,
    clearActionLabel: String? = null,
    onClear: (() -> Unit)? = null,
    clearEnabled: Boolean = false,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = NativePickerActionsArrangement) {
        if (clearActionLabel != null && onClear != null) {
            TextButton(onClick = onClear, enabled = clearEnabled) { Text(clearActionLabel) }
        }
        NativePickerDoneButton(doneLabel, canCommit, onCommit)
    }
}

@Composable
private fun NativePickerDoneButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
    ) {
        Text(label)
    }
}

@Composable
private fun NativePickerContainer(
    title: String,
    environment: NativePresentationEnvironment,
    labels: NativePickerLabels,
    canCommit: Boolean,
    clearActionLabel: String? = null,
    onClear: (() -> Unit)? = null,
    onCommit: () -> Unit,
    onDismissRequest: () -> Unit,
    detent: NativeSheetDetent = NativeSheetDetent.Medium,
    minimum: HalfHeightMinimum? = null,
    content: @Composable () -> Unit,
) {
    IosNativeSheet(
        onDismissRequest = onDismissRequest,
        environment = environment,
        detent = detent,
        minimum = minimum,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                NativePickerDoneButton(labels.done, canCommit, onCommit)
            }
            if (clearActionLabel != null && onClear != null) {
                TextButton(onClick = onClear) {
                    Text(clearActionLabel)
                }
            }
            content()
        }
    }
}

internal fun nativeDatePickerDetent(usesAccessibilityTextLayout: Boolean): NativeSheetDetent =
    if (usesAccessibilityTextLayout) {
        NativeSheetDetent.Large
    } else {
        NativeSheetDetent.Medium
    }

internal fun nativeDatePickerHeight(usesAccessibilityTextLayout: Boolean): Dp =
    if (usesAccessibilityTextLayout) 450.dp else DatePickerHeight

@OptIn(ExperimentalForeignApi::class)
internal class PickerChangeTarget(
    private val onChanged: (UIDatePicker) -> Unit,
) : NSObject() {
    @ObjCAction
    fun pickerChanged(sender: UIDatePicker) = onChanged(sender)
}

/**
 * One stable owner for a native picker's presentation and target/action bridge. UIKit may retain the
 * view created by [UIKitView] across recompositions, so reseeding must not replace this owner or its
 * [changeTarget].
 */
@OptIn(ExperimentalForeignApi::class)
internal class NativePickerSession<T>(
    candidate: T,
    pending: T?,
    candidateFromPicker: (UIDatePicker) -> T,
    reconcile: (T) -> T?,
    writePendingToPicker: (UIDatePicker, T) -> Unit,
    onPicked: (T) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val presentation = NativePickerPresentationState(candidate = candidate, pending = pending)
    private val wiring = NativePickerCallbackWiring(
        presentation = presentation,
        candidateFromPicker = candidateFromPicker,
        reconcile = reconcile,
        writePendingToPicker = writePendingToPicker,
        onPicked = onPicked,
        onDismissRequest = onDismissRequest,
    )

    val changeTarget: PickerChangeTarget
        get() = wiring.changeTarget

    fun reseed(candidate: T, pending: T?) = presentation.update(candidate, pending)

    fun updateCallbacks(
        candidateFromPicker: ((UIDatePicker) -> T)? = null,
        reconcile: ((T) -> T?)? = null,
        writePendingToPicker: ((UIDatePicker, T) -> Unit)? = null,
        onPicked: (T) -> Unit,
        onDismissRequest: () -> Unit,
    ) = wiring.updateCallbacks(
        candidateFromPicker = candidateFromPicker,
        reconcile = reconcile,
        writePendingToPicker = writePendingToPicker,
        onPicked = onPicked,
        onDismissRequest = onDismissRequest,
    )

    fun commit() = wiring.commit()

    fun dismiss() = wiring.dismiss()
}

/**
 * Stable production bridge from UIKit target/action events and sheet actions to one presentation's
 * current callbacks. Tests drive this bridge with real [UIDatePicker] instances so callback wiring,
 * not only the state holder, remains executable.
 */
@OptIn(ExperimentalForeignApi::class)
internal class NativePickerCallbackWiring<T>(
    private val presentation: NativePickerPresentationState<T>,
    candidateFromPicker: (UIDatePicker) -> T,
    reconcile: (T) -> T?,
    writePendingToPicker: (UIDatePicker, T) -> Unit,
    onPicked: (T) -> Unit,
    onDismissRequest: () -> Unit,
) {
    private var currentCandidateFromPicker = candidateFromPicker
    private var currentReconcile = reconcile
    private var currentWritePendingToPicker = writePendingToPicker
    private var currentOnPicked = onPicked
    private var currentOnDismissRequest = onDismissRequest

    val changeTarget = PickerChangeTarget(::pickerChanged)

    fun updateCallbacks(
        candidateFromPicker: ((UIDatePicker) -> T)? = null,
        reconcile: ((T) -> T?)? = null,
        writePendingToPicker: ((UIDatePicker, T) -> Unit)? = null,
        onPicked: (T) -> Unit,
        onDismissRequest: () -> Unit,
    ) {
        candidateFromPicker?.let { currentCandidateFromPicker = it }
        reconcile?.let { currentReconcile = it }
        writePendingToPicker?.let { currentWritePendingToPicker = it }
        currentOnPicked = onPicked
        currentOnDismissRequest = onDismissRequest
    }

    fun commit() {
        // The rule may have changed its answer since the value was chosen.
        val pending = presentation.pending ?: return
        if (currentReconcile(pending) == pending) presentation.commit()?.let(currentOnPicked)
    }

    fun dismiss() {
        if (presentation.dismiss()) currentOnDismissRequest()
    }

    private fun pickerChanged(picker: UIDatePicker) {
        if (!presentation.acceptsChanges) return
        val candidate = currentCandidateFromPicker(picker)
        val pending = currentReconcile(candidate)
        presentation.update(pending ?: candidate, pending, selection = pending ?: candidate)
        if (pending != null && pending != candidate) {
            currentWritePendingToPicker(picker, pending)
        }
    }
}

/** Stable, testable owner for one iOS presentation's candidate and terminal callback boundary. */
internal class NativePickerPresentationState<T>(
    candidate: T,
    pending: T?,
) {
    var candidate by mutableStateOf(candidate)
        private set
    var pending by mutableStateOf(pending)
        private set

    /** The chosen value, kept while the rule refuses it. [pending] is null then. */
    var selection by mutableStateOf(pending)
        private set
    private var terminated by mutableStateOf(false)

    val canCommit: Boolean
        get() = pending != null && !terminated

    val acceptsChanges: Boolean
        get() = !terminated

    fun update(candidate: T, pending: T?, selection: T? = pending) {
        if (terminated) return
        this.candidate = candidate
        this.pending = pending
        this.selection = selection
    }

    fun commit(): T? {
        val value = pending?.takeUnless { terminated }
        if (value != null) terminated = true
        return value
    }

    fun dismiss(): Boolean {
        if (terminated) return false
        terminated = true
        return true
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun LocalDate.toNativePickerNSDate(zone: NSTimeZone = nativeDatePickerTimeZone()): NSDate {
    val components = NSDateComponents().apply {
        year = this@toNativePickerNSDate.year.toLong()
        month = this@toNativePickerNSDate.monthNumber.toLong()
        day = this@toNativePickerNSDate.dayOfMonth.toLong()
        hour = DATE_NOON_HOUR
    }
    return checkNotNull(nativeDatePickerCalendar(zone).dateFromComponents(components))
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSDate.toNativePickerLocalDate(zone: NSTimeZone = nativeDatePickerTimeZone()): LocalDate {
    val calendar = nativeDatePickerCalendar(zone)
    return LocalDate(
        year = calendar.component(NSCalendarUnitYear, this).toInt(),
        monthNumber = calendar.component(NSCalendarUnitMonth, this).toInt(),
        dayOfMonth = calendar.component(NSCalendarUnitDay, this).toInt(),
    )
}

@OptIn(ExperimentalForeignApi::class)
internal fun LocalTime.toNativePickerNSDate(): NSDate {
    val components = NSDateComponents().apply {
        year = TIME_REFERENCE_YEAR
        month = 1
        day = 1
        hour = this@toNativePickerNSDate.hour.toLong()
        minute = this@toNativePickerNSDate.minute.toLong()
    }
    return checkNotNull(nativePickerCalendar().dateFromComponents(components))
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSDate.toNativePickerLocalTime(): LocalTime {
    val calendar = nativePickerCalendar()
    return LocalTime(
        hour = calendar.component(NSCalendarUnitHour, this).toInt(),
        minute = calendar.component(NSCalendarUnitMinute, this).toInt(),
    )
}

/**
 * The device's current offset as a fixed zone. UIKit's "today" is then the local day, and every civil day exists: in a
 * real zone that skipped one, UIDatePicker shifts the date and throws while laying out that month.
 */
@OptIn(ExperimentalForeignApi::class)
private fun nativeDatePickerTimeZone(): NSTimeZone =
    NSTimeZone.timeZoneForSecondsFromGMT(NSTimeZone.defaultTimeZone.secondsFromGMT)

/** The zone a picker shows dates in, which its dates must be read and written in. */
@OptIn(ExperimentalForeignApi::class)
private fun UIDatePicker.nativePickerTimeZone(): NSTimeZone = timeZone ?: nativeDatePickerTimeZone()

@OptIn(ExperimentalForeignApi::class)
private fun UIDatePicker.nativePickerLocalDate(): LocalDate = date.toNativePickerLocalDate(nativePickerTimeZone())

/** ISO dates are Gregorian whichever calendar the picker displays. */
@OptIn(ExperimentalForeignApi::class)
private fun nativeDatePickerCalendar(zone: NSTimeZone): NSCalendar =
    NSCalendar(NSCalendarIdentifierGregorian).apply { timeZone = zone }

@OptIn(ExperimentalForeignApi::class)
private fun nativePickerCalendar(): NSCalendar {
    val systemTimeZone = NSTimeZone.localTimeZone
    return NSCalendar(NSCalendarIdentifierGregorian).apply {
        timeZone = systemTimeZone
    }
}
