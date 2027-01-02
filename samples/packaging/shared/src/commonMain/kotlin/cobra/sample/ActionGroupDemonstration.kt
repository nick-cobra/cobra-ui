package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.NativeActionGroup
import cobra.ui.NativeButton
import cobra.ui.NativeButtonStyle

class ActionGroupDemonstrationState {
    internal var lastAction by mutableStateOf("None")
}

@Composable
internal fun ActionGroupDemonstration(state: ActionGroupDemonstrationState) {
    CobraTheme(applyMaterialTheme = false) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Action group", style = MaterialTheme.typography.titleMedium)
            Text("Last action: ${state.lastAction}")
            // With this space the labels do not fit side by side in a window of 320 points.
            NativeActionGroup(spacing = 24.dp) {
                NativeButton("Report", { state.lastAction = "Report" })
                NativeButton("Complete job", { state.lastAction = "Complete job" }, style = NativeButtonStyle.Prominent)
            }
            Text("The main action fills the row")
            NativeActionGroup {
                NativeButton("Go back", { state.lastAction = "Go back" })
                NativeButton(
                    "Continue to payment",
                    { state.lastAction = "Continue to payment" },
                    Modifier.fillRemainingWidth(),
                    style = NativeButtonStyle.Prominent,
                )
            }
        }
    }
}
