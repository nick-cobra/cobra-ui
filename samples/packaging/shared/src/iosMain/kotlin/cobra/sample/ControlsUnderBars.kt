package cobra.sample

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cobra.ui.NativeButton
import cobra.ui.NativeButtonStyle
import cobra.ui.NativeIconButton
import cobra.ui.NativeSegment
import cobra.ui.NativeSegmentedControl
import cobra.ui.NativeSwitch
import cobra.ui.createCobraUIContentController
import cobra.ui.nativePresentationAppearance
import platform.UIKit.UIViewController

/**
 * Every native control in a page that scrolls between a fixed Compose header and a fixed Compose bar. It starts
 * [scrolledBy] points down. The bars count their taps, and so do the controls.
 */
public fun createControlsUnderBars(scrolledBy: Int): UIViewController = createCobraUIContentController {
    PackagingTheme(dark = nativePresentationAppearance().dark) {
        val start = with(LocalDensity.current) { scrolledBy.dp.roundToPx() }
        val scroll = remember { ScrollState(start) }
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer).safeDrawingPadding()) {
            Bar("Header")
            Surface(Modifier.weight(1f), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.verticalScroll(scroll)) {
                    for (group in 1..6) Controls(group)
                }
            }
            Bar("Bar")
        }
    }
}

@Composable
private fun Bar(name: String) {
    var taps by remember { mutableIntStateOf(0) }
    Button({ taps++ }, Modifier.fillMaxWidth().padding(8.dp)) { Text("$name: $taps taps") }
}

@Composable
private fun Controls(group: Int) {
    var taps by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf("week") }
    var on by remember { mutableStateOf(true) }
    Place { NativeButton("Save $group: $taps taps", { taps++ }, style = NativeButtonStyle.Prominent) }
    Place { NativeButton("Open $group", {}) }
    Place { NativeIconButton(SampleIcons.Share, "Share $group", {}) }
    Place { NativeSegmentedControl(listOf(NativeSegment("week", "Week $group"), NativeSegment("month", "Month $group")), selected, { selected = it }) }
    Place { NativeSwitch(on, { on = it }, contentDescription = "Reminders $group") }
    Place {
        Row(
            Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { on = it }.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Same reminders $group", Modifier.weight(1f))
            NativeSwitch(on, onCheckedChange = null)
        }
    }
}

@Composable
private fun Place(control: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 4.dp), contentAlignment = Alignment.Center) { control() }
}
