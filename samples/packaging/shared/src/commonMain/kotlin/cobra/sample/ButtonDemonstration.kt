package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.NativeButton
import cobra.ui.NativeButtonRole
import cobra.ui.NativeButtonStyle

class ButtonDemonstrationState {
    /** Counts taps on every button in the section, so a tap on a disabled or busy one would show. */
    internal var taps by mutableIntStateOf(0)
}

private class ButtonExample(
    val label: String,
    val style: NativeButtonStyle,
    val role: NativeButtonRole = NativeButtonRole.Normal,
    val busyLabel: String? = null,
)

private val ReadyButtons = examples("Add note", "Save note", "Discard draft", "Delete note", "Skip note", "Remove note")
private val DisabledButtons = examples("Share note", "Send note", "Clear draft", "Erase note", "Hide note", "Drop note")
private val BusyButtons = examples(
    "Load notes", "Sync notes", "Revert draft", "Reset notes", "Find notes", "Undo draft",
    busyLabels = listOf("Loading", "Syncing", "Reverting", "Resetting", "Searching", "Undoing"),
)

private fun examples(
    standard: String,
    prominent: String,
    standardDestructive: String,
    prominentDestructive: String,
    plain: String,
    plainDestructive: String,
    busyLabels: List<String?> = List(6) { null },
) = listOf(
    ButtonExample(standard, NativeButtonStyle.Standard, busyLabel = busyLabels[0]),
    ButtonExample(prominent, NativeButtonStyle.Prominent, busyLabel = busyLabels[1]),
    ButtonExample(standardDestructive, NativeButtonStyle.Standard, NativeButtonRole.Destructive, busyLabels[2]),
    ButtonExample(prominentDestructive, NativeButtonStyle.Prominent, NativeButtonRole.Destructive, busyLabels[3]),
    ButtonExample(plain, NativeButtonStyle.Plain, busyLabel = busyLabels[4]),
    ButtonExample(plainDestructive, NativeButtonStyle.Plain, NativeButtonRole.Destructive, busyLabels[5]),
)

@Composable
internal fun ButtonDemonstration(state: ButtonDemonstrationState) {
    CobraTheme(applyMaterialTheme = false) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Native buttons", style = MaterialTheme.typography.titleMedium)
            Text("Button taps: ${state.taps}")
            ButtonExamples("Ready", ReadyButtons, state)
            ButtonExamples("Disabled", DisabledButtons, state, enabled = false)
            ButtonExamples("Busy", BusyButtons, state, busy = true)
            Text("160 wide", style = MaterialTheme.typography.labelLarge)
            NativeButton("Save changes", { state.taps++ }, Modifier.width(160.dp), style = NativeButtonStyle.Prominent)
            Text("300 wide", style = MaterialTheme.typography.labelLarge)
            NativeButton(
                "Download the training schedule",
                { state.taps++ },
                Modifier.width(300.dp),
                style = NativeButtonStyle.Prominent,
            )
            NativeButton(
                "See every training session of this season",
                { state.taps++ },
                Modifier.width(300.dp),
                style = NativeButtonStyle.Plain,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonExamples(
    title: String,
    examples: List<ButtonExample>,
    state: ButtonDemonstrationState,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    Text(title, style = MaterialTheme.typography.labelLarge)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 2,
    ) {
        for (example in examples) {
            NativeButton(
                label = example.label,
                onClick = { state.taps++ },
                style = example.style,
                role = example.role,
                enabled = enabled,
                busy = busy,
                busyLabel = example.busyLabel,
            )
        }
    }
}
