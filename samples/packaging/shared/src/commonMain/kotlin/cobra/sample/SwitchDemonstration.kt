package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.NativeSwitch

class SwitchDemonstrationState {
    private val values = mutableStateMapOf("Reminders" to true, "Purple" to true, "Backup" to true, "Weekly report" to true)

    /** Counts every change that a switch reports, so one from a disabled switch would show. */
    internal var changes by mutableIntStateOf(0)
        private set

    internal fun isOn(name: String) = values[name] ?: false

    internal fun change(name: String, on: Boolean) {
        changes++
        // Stands for an app that does not take the change.
        if (name != "Locked") values[name] = on
    }
}

@Composable
internal fun SwitchDemonstration(state: SwitchDemonstrationState) {
    CobraTheme(applyMaterialTheme = false) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Native switches", style = MaterialTheme.typography.titleMedium)
            Text("Switch changes: ${state.changes}")
            Text("On and off", style = MaterialTheme.typography.labelLarge)
            Switches(state, "Reminders", "Sounds")
            Text("Disabled", style = MaterialTheme.typography.labelLarge)
            Switches(state, "Backup", "Roaming", enabled = false)
            Text("With the app's own accent, and one that the app keeps off", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                CobraTheme(accent = Color(0xFF7A1FA2)) { SwitchExample(state, "Purple") }
                SwitchExample(state, "Locked")
            }
            Text("In a row", style = MaterialTheme.typography.labelLarge)
            SwitchRow(state, "Show completed tasks")
            SwitchRow(state, "Weekly report", enabled = false)
        }
    }
}

@Composable
private fun Switches(state: SwitchDemonstrationState, vararg names: String, enabled: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        for (name in names) SwitchExample(state, name, enabled)
    }
}

@Composable
private fun SwitchExample(state: SwitchDemonstrationState, name: String, enabled: Boolean = true) {
    NativeSwitch(state.isOn(name), { state.change(name, it) }, enabled = enabled, contentDescription = name)
}

/** The whole row is the control. Its switch only shows the value. */
@Composable
private fun SwitchRow(state: SwitchDemonstrationState, name: String, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(state.isOn(name), enabled = enabled, role = Role.Switch) { state.change(name, it) }
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f))
        NativeSwitch(state.isOn(name), onCheckedChange = null, enabled = enabled)
    }
}
