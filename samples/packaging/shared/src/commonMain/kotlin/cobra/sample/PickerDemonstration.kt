package cobra.sample

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import cobra.ui.NativeDatePickerSheet
import cobra.ui.NativePickerLabels
import cobra.ui.NativeTimePickerSheet
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

/** The retained consumer owns committed values; a presentation owns only its pending choice. */
public class PackagingPickerState {
    public var date: LocalDate? by mutableStateOf(LocalDate(2026, 7, 14))
    public var time: LocalTime by mutableStateOf(LocalTime(18, 0))
    public var augustOnly: Boolean by mutableStateOf(false)
    internal var dateVisible: Boolean by mutableStateOf(false)
    internal var timeVisible: Boolean by mutableStateOf(false)
}

private val SampleDateBounds = LocalDate(2026, 1, 1)..LocalDate(2026, 12, 31)
private val SampleSelectableDate: (LocalDate) -> Boolean = {
    it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY
}
private val SamplePickerLabels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")
private const val TASK_DATE_PICKER_STATE = "task-date"
private const val TASK_TIME_PICKER_STATE = "task-time"

@Composable
internal fun PickerDemonstration(state: PackagingPickerState) {
    val pendingStates = rememberSaveableStateHolder()
    val bounds = if (state.augustOnly) LocalDate(2026, 8, 1)..LocalDate(2026, 8, 31) else SampleDateBounds
    val colours = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val environment = rememberNativePresentationEnvironment { body ->
        PackagingPresentationTheme(colours, fontScale, body)
    }
    // Retire pending saveable values on either terminal outcome, before the provider can save them.
    fun finishDatePresentation() {
        pendingStates.removeState(TASK_DATE_PICKER_STATE)
        state.dateVisible = false
    }
    fun finishTimePresentation() {
        pendingStates.removeState(TASK_TIME_PICKER_STATE)
        state.timeVisible = false
    }
    TextButton(onClick = { state.augustOnly = !state.augustOnly }) {
        Text(if (state.augustOnly) "Date range: August 2026" else "Date range: 2026")
    }
    Text("Task date: ${state.date ?: "Not set"}")
    Button(onClick = { state.dateVisible = true }) { Text("Choose date") }
    Text("Task time: ${state.time}")
    Button(onClick = { state.timeVisible = true }) { Text("Choose time") }

    if (state.dateVisible) {
        pendingStates.SaveableStateProvider(TASK_DATE_PICKER_STATE) {
            NativeDatePickerSheet(
                title = "Task date",
                initial = state.date,
                environment = environment,
                labels = SamplePickerLabels,
                bounds = bounds,
                yearRange = 2026..2026,
                selectable = SampleSelectableDate,
                onPicked = { state.date = it; finishDatePresentation() },
                onDismissRequest = ::finishDatePresentation,
            )
        }
    }
    if (state.timeVisible) {
        pendingStates.SaveableStateProvider(TASK_TIME_PICKER_STATE) {
            NativeTimePickerSheet(
                title = "Task time",
                initial = state.time,
                environment = environment,
                labels = SamplePickerLabels,
                onPicked = { state.time = it; finishTimePresentation() },
                onDismissRequest = ::finishTimePresentation,
            )
        }
    }
}
