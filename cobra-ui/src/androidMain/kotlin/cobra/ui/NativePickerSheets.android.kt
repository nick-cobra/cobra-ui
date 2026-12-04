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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
private class NativeDatePending(val state: DatePickerState, val openingMillis: Long?)

@OptIn(ExperimentalMaterial3Api::class)
private fun DatePickerState.selectedDate(): LocalDate? = selectedDateMillis?.let { millis ->
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date
}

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
    val openingSelection = remember(initial, bounds, selectable) {
        initialNativeDateSelection(initial, bounds, selectable)
    }
    val openingDisplayMillis = remember(openingCandidate) {
        openingCandidate.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
    }
    val initialDateMillis = remember(openingSelection) {
        if (openingSelection == null) {
            null
        } else {
            openingSelection.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        }
    }
    var pendingDateMillis by rememberSaveable(
        initialDateMillis,
        bounds?.start,
        bounds?.endInclusive,
        yearRange,
    ) { mutableStateOf(initialDateMillis) }
    val currentSelectable = rememberUpdatedState(selectable)
    val selectableDates = remember(bounds) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val date = Instant.fromEpochMilliseconds(utcTimeMillis)
                    .toLocalDateTime(TimeZone.UTC)
                    .date
                return (bounds == null || date in bounds) && currentSelectable.value(date)
            }
        }
    }
    val state = key(initialDateMillis, bounds, yearRange) {
        rememberDatePickerState(
            initialSelectedDateMillis = pendingDateMillis,
            initialDisplayedMonthMillis = initialDateMillis ?: openingDisplayMillis,
            yearRange = yearRange ?: DatePickerDefaults.YearRange,
            selectableDates = selectableDates,
        )
    }
    LaunchedEffect(state.selectedDateMillis) {
        pendingDateMillis = state.selectedDateMillis
    }
    return NativeDatePending(state, initialDateMillis)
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
    val state = rememberNativeDatePending(initial, bounds, yearRange, selectable).state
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
                NativePickerAction(labels.confirm, enabled = state.selectedDateMillis != null && !finished) {
                    val picked = state.selectedDate()
                    if (picked != null && !finished) {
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
    var committed by remember(pending.openingMillis, bounds, yearRange) { mutableStateOf(false) }

    DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null && !committed,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                onClick = {
                    val picked = state.selectedDate()
                    if (picked != null && !committed) {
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
