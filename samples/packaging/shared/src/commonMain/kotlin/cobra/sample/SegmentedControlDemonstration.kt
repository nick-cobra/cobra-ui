package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.ui.NativeButton
import cobra.ui.NativeSegment
import cobra.ui.NativeSegmentedControl

class SegmentedControlDemonstrationState {
    /** Counts what every control in the section reports, so a second report or one from a disabled control would show. */
    internal var taps by mutableIntStateOf(0)
    internal var sessions by mutableStateOf("Upcoming")
    internal var plans by mutableStateOf("Weekend matches")
    internal var answer by mutableStateOf<String?>(null)
    internal var answers by mutableStateOf(Answers)
}

private fun segments(vararg labels: String) = labels.map { NativeSegment(id = it, label = it) }

private val Appearances = segments("System", "Light", "Dark")
private val Periods = segments("Day", "Week", "All")
private val Sessions = segments("Upcoming", "Completed")
private val Plans = segments("Training sessions", "Weekend matches")
private val Answers = listOf(NativeSegment("yes", "Yes", testTag = "answer-yes"), NativeSegment("no", "No", testTag = "answer-no"))

/** Another label for the same answers, as in another language, and one more. */
private val OtherAnswers = listOf(
    NativeSegment("maybe", "Maybe", testTag = "answer-maybe"),
    NativeSegment("yes", "Sure", testTag = "answer-yes"),
    NativeSegment("no", "Sorry", testTag = "answer-no"),
)
private val Places = segments("Home", "Away")

@Composable
internal fun SegmentedControlDemonstration(
    state: SegmentedControlDemonstrationState,
    appearance: String,
    onAppearance: (String) -> Unit,
) {
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Segmented controls", style = MaterialTheme.typography.titleMedium)
        Text("Segment taps: ${state.taps}")
        NativeSegmentedControl(Appearances, appearance, { state.taps++; onAppearance(it) })
        Text("Disabled choice", style = MaterialTheme.typography.labelLarge)
        NativeSegmentedControl(Periods, "Week", { state.taps++ }, enabled = false)
        Text("Full width", style = MaterialTheme.typography.labelLarge)
        NativeSegmentedControl(Sessions, state.sessions, { state.taps++; state.sessions = it }, Modifier.fillMaxWidth())
        Text("Long labels", style = MaterialTheme.typography.labelLarge)
        NativeSegmentedControl(Plans, state.plans, { state.taps++; state.plans = it }, Modifier.width(160.dp))
        Text("Can you come?", style = MaterialTheme.typography.labelLarge)
        NativeSegmentedControl(state.answers, state.answer, { state.taps++; state.answer = it })
        NativeButton("Clear answer", { state.answer = null })
        NativeButton("Other answers", { state.answer = null; state.answers = if (state.answers == Answers) OtherAnswers else Answers })
        Text("Disabled without a choice", style = MaterialTheme.typography.labelLarge)
        NativeSegmentedControl(Places, null, { state.taps++ }, enabled = false)
    }
}
