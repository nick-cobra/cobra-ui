package cobra.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Instant

private const val MONTH_TURN_MILLIS = 1_000L

/** What a day must satisfy. Material re-checks a day it has drawn only when it is given another instance. */
@OptIn(ExperimentalMaterial3Api::class)
private class NativeSelectableDates(
    private val bounds: ClosedRange<LocalDate>?,
    selectable: (LocalDate) -> Boolean,
    private val rule: NativeSelectableRule,
) : SelectableDates {
    /** Null once other dates have replaced these. */
    private var selectable: ((LocalDate) -> Boolean)? = selectable
    private val months = mutableMapOf<YearMonth, NativeCalendarMonth>()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var lastAsked: LocalDate? = null

    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        val date = utcTimeMillis.toUtcDate()
        // Material's text entry keeps the dates it was opened with.
        if (selectable == null) return Snapshot.withoutReadObservation { isAllowed(date) }
        // Looking for a day to offer in a month that has none, Material steps one day past the end of the month. That
        // day may not be drawn, so the question is not watched. A month that is drawn asks about its days again.
        val previous = lastAsked
        if (previous != null && previous.yearMonth != date.yearMonth && abs(previous.daysUntil(date)) == 1) {
            return Snapshot.withoutReadObservation { isAllowed(date) }
        }
        lastAsked = date
        val month = months.getOrPut(date.yearMonth) { NativeCalendarMonth(this) }
        month.hasAnswered(month.rollCall)
        return rule.observe(NativeCalendarDay(month, date)) { isAllowed(date) }
    }

    /** Called on any thread when what a day of [month] read has changed. */
    fun onChanged(month: NativeCalendarMonth) {
        month.changed = true
        changes.trySend(Unit)
    }

    /** Stops watching a month that has left as soon as it changes, so that it costs nothing when it comes back. */
    suspend fun releaseMonthsThatChangeAfterLeaving() {
        for (change in changes) {
            val changed = months.values.filter { it.changed }
            // Had one of them been drawn, it would have replaced these dates by the end of this wait, which ends this
            // call. A month that changes during the wait gets a wait of its own.
            awaitComposition()
            release { it in changed }
        }
    }

    /** Stops watching the months that are no longer drawn. The ones that are ask about their days again when called. */
    suspend fun releaseMonthsThatLeft() {
        val asked = months.values.toList()
        asked.forEach { it.call() }
        awaitComposition()
        release { it in asked && !it.answered }
    }

    private suspend fun awaitComposition() {
        // The first frame may already be past its composition.
        repeat(2) { withFrameNanos { } }
    }

    private fun release(hasLeft: (NativeCalendarMonth) -> Boolean) {
        val left = months.values.filter(hasLeft)
        months.values.removeAll(left.toSet())
        rule.forget { it in left }
    }

    /** Compose watches what this reads when it is called in a composition, as it is for Confirm. */
    fun isAllowed(date: LocalDate): Boolean {
        val selectable = selectable ?: return rule.dates?.isAllowed(date) ?: false
        return (bounds == null || date in bounds) && selectable(date)
    }

    /** Lets go of the app's rule and of the days that it was asked about. */
    fun retire() {
        selectable = null
        release { true }
    }
}

/**
 * A month that the calendar asked [dates] about. A month asks about its first and last days each time it is composed,
 * so while it is drawn Compose composes it again when [changed] or [rollCall] is set. Once it has left, nothing reads
 * them.
 */
private class NativeCalendarMonth(val dates: NativeSelectableDates) {
    var changed by mutableStateOf(false)
    var rollCall by mutableIntStateOf(0)
        private set
    private var lastAnswered = 0
    val answered: Boolean get() = lastAnswered == rollCall

    fun call() {
        rollCall += 1
    }

    fun hasAnswered(call: Int) {
        lastAnswered = call
    }
}

private data class NativeCalendarDay(val month: NativeCalendarMonth, val date: LocalDate)

/** Counts the times that a month still drawn found one of its days changed, so the days can be checked again. */
private class NativeSelectableRule {
    var changes by mutableIntStateOf(0)
        private set
    var dates: NativeSelectableDates? = null
        private set
    private val observer = SnapshotStateObserver { it() }
    private val onChanged: (NativeCalendarDay) -> Unit = { it.month.dates.onChanged(it.month) }

    fun observe(day: NativeCalendarDay, isAllowed: () -> Boolean): Boolean {
        if (day.month.changed) changes += 1
        var allowed = false
        observer.observeReads(day, onChanged) { allowed = isAllowed() }
        return allowed
    }

    fun forget(isForgotten: (NativeCalendarMonth) -> Boolean) =
        observer.clearIf { isForgotten((it as NativeCalendarDay).month) }

    fun use(dates: NativeSelectableDates) {
        val earlier = this.dates
        this.dates = dates
        if (earlier !== dates) earlier?.retire()
    }

    fun start() = observer.start()

    fun stop() {
        observer.stop()
        observer.clear()
    }
}

/** One picker's state, with the limits and rule of the current composition. */
@OptIn(ExperimentalMaterial3Api::class)
private class NativeLimitedDatePickerState(
    state: DatePickerState,
    override val selectableDates: SelectableDates,
) : DatePickerState by state

@OptIn(ExperimentalMaterial3Api::class)
private class NativeDatePending(
    val state: DatePickerState,
    val openingMillis: Long?,
    private val selectableDates: NativeSelectableDates,
) {
    fun isAllowed(date: LocalDate): Boolean = selectableDates.isAllowed(date)
}

private fun LocalDate.toUtcMillis(): Long = atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

private fun Long.toUtcDate(): LocalDate = Instant.fromEpochMilliseconds(this).toLocalDateTime(TimeZone.UTC).date

@OptIn(ExperimentalMaterial3Api::class)
private fun DatePickerState.selectedDate(): LocalDate? = selectedDateMillis?.toUtcDate()

/** The saveable pending selection and bounds rules shared by the dialog and the embeddable content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberNativeDatePending(
    initial: LocalDate?,
    bounds: ClosedRange<LocalDate>?,
    yearRange: IntRange?,
    selectable: (LocalDate) -> Boolean,
): NativeDatePending {
    val openingCandidate = remember(initial) {
        initial ?: Clock.System.now()
            .toLocalDateTime(TimeZone.currentSystemDefault())
            .date
    }
    val initialSelection = remember(initial) {
        initialNativeDateSelection(initial, bounds, selectable)
    }
    val openingDisplayMillis = remember(openingCandidate) {
        openingCandidate.toUtcMillis()
    }
    val initialDateMillis = remember(initialSelection) {
        initialSelection?.toUtcMillis()
    }
    var pendingDateMillis by rememberSaveable(initial, yearRange) {
        mutableStateOf(initialDateMillis)
    }
    val rule = remember { NativeSelectableRule() }
    DisposableEffect(rule) {
        rule.start()
        onDispose(rule::stop)
    }
    val selectableDates = remember(bounds, selectable, rule.changes) { NativeSelectableDates(bounds, selectable, rule) }
    DisposableEffect(selectableDates) {
        rule.use(selectableDates)
        onDispose { }
    }
    val state = key(initial, yearRange) {
        rememberDatePickerState(
            initialSelectedDateMillis = pendingDateMillis,
            initialDisplayedMonthMillis = initialDateMillis ?: openingDisplayMillis,
            yearRange = yearRange ?: DatePickerDefaults.YearRange,
            selectableDates = selectableDates,
        )
    }
    LaunchedEffect(selectableDates) { selectableDates.releaseMonthsThatChangeAfterLeaving() }
    // Text entry takes the calendar away, and with it the month that was drawn.
    LaunchedEffect(selectableDates, state.displayedMonthMillis, state.displayMode) {
        // While a turn is still moving, the month that is leaving is drawn as well.
        delay(MONTH_TURN_MILLIS)
        selectableDates.releaseMonthsThatLeft()
    }
    LaunchedEffect(state.selectedDateMillis) {
        pendingDateMillis = state.selectedDateMillis
    }
    // A choice the limits still allow is kept. One they exclude, or one restored after they moved, goes to the
    // nearest limit, as it does when the picker opens. One the rule refuses stays, but cannot be confirmed.
    LaunchedEffect(state, selectableDates) {
        val selected = state.selectedDate() ?: return@LaunchedEffect
        val nearest = clampNativeDateCandidate(selected, bounds)
        if (nearest != selected) {
            state.selectedDateMillis = nearest.toUtcMillis()
            state.displayedMonthMillis = nearest.toUtcMillis()
        }
    }
    val limited = remember(state, selectableDates) { NativeLimitedDatePickerState(state, selectableDates) }
    return NativeDatePending(limited, initialDateMillis, selectableDates)
}

/** The Material calendar and its actions, laid out in the host's own composition. */
@OptIn(ExperimentalMaterial3Api::class)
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
    val pending = rememberNativeDatePending(initial, bounds, yearRange, selectable)
    val state = pending.state
    val selectedDate = state.selectedDate()
    val canConfirm = selectedDate != null && pending.isAllowed(selectedDate)
    var finished by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        // A bounded host keeps the actions on screen and scrolls the calendar above them; a host
        // that already scrolls offers no height to divide.
        val bounded = constraints.hasBoundedHeight
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                modifier = if (bounded) {
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                } else {
                    Modifier
                },
            ) { DatePicker(state = state) }
            NativePickerContentActions {
                if (clearActionLabel != null && onClear != null) {
                    NativePickerAction(clearActionLabel, enabled = !finished) {
                        if (!finished) {
                            finished = true
                            onClear()
                        }
                    }
                }
                NativePickerAction(labels.confirm, enabled = canConfirm && !finished) {
                    val picked = state.selectedDate()
                    if (picked != null && pending.isAllowed(picked) && !finished) {
                        finished = true
                        onPicked(picked)
                    }
                }
            }
        }
    }
}

/** Material time input and its confirm action, laid out in the host's own composition. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public actual fun NativeTimePickerContent(
    initial: LocalTime,
    labels: NativePickerLabels,
    androidUses24HourClock: Boolean?,
    onPicked: (LocalTime) -> Unit,
    modifier: Modifier,
) {
    val uses24Hour = androidUses24HourClock ?: rememberNativeUses24HourClock()
    var finished by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val state = key(initial, uses24Hour) {
            rememberTimePickerState(
                initialHour = initial.hour,
                initialMinute = initial.minute,
                is24Hour = uses24Hour,
            )
        }
        TimeInput(state = state)
        NativePickerContentActions {
            NativePickerAction(labels.confirm, enabled = !finished) {
                if (!finished) {
                    finished = true
                    onPicked(LocalTime(state.hour, state.minute))
                }
            }
        }
    }
}

@Composable
private fun NativePickerContentActions(actions: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) { actions() }
}

@Composable
private fun NativePickerAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        onClick = onClick,
    ) { Text(label) }
}

/** Android retains the Material calendar dialog and its saveable pending selection. */
@OptIn(ExperimentalMaterial3Api::class)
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
    val pending = rememberNativeDatePending(initial, bounds, yearRange, selectable)
    val state = pending.state
    val selectedDate = state.selectedDate()
    val canConfirm = selectedDate != null && pending.isAllowed(selectedDate)
    var committed by remember(pending.openingMillis, yearRange) { mutableStateOf(false) }

    DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                enabled = canConfirm && !committed,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                onClick = {
                    val picked = state.selectedDate()
                    if (picked != null && pending.isAllowed(picked) && !committed) {
                        committed = true
                        onPicked(picked)
                    }
                },
            ) { Text(labels.confirm) }
        },
        dismissButton = {
            TextButton(
                onClick = onClear ?: onDismissRequest,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Text(clearActionLabel ?: labels.cancel)
            }
        },
    ) {
        DatePicker(state = state)
    }
}

/** Android deliberately keeps the Material time-input dialog and its live clock-cycle re-key. */
@OptIn(ExperimentalMaterial3Api::class)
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
    val uses24Hour = androidUses24HourClock ?: rememberNativeUses24HourClock()
    val openingUses24Hour = remember { uses24Hour }
    LaunchedEffect(uses24Hour) {
        if (uses24Hour != openingUses24Hour) onDismissRequest()
    }
    val state = key(initial, uses24Hour) {
        rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
            is24Hour = uses24Hour,
        )
    }
    var committed by remember(initial, uses24Hour) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(title) },
        text = { TimeInput(state = state) },
        confirmButton = {
            TextButton(
                enabled = !committed,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                onClick = {
                    if (!committed) {
                        committed = true
                        onPicked(LocalTime(state.hour, state.minute))
                    }
                },
            ) { Text(labels.confirm) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismissRequest,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) { Text(labels.cancel) }
        },
    )
}
