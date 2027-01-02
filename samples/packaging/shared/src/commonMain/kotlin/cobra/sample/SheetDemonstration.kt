package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cobra.ui.NativeSheet
import cobra.ui.NativeSheetBackground
import cobra.ui.NativeSheetContentHeight
import cobra.ui.NativeSheetDetent
import cobra.ui.rememberNativePresentationEnvironment

public class SheetDemonstrationState {
    public var visible: Boolean by mutableStateOf(false)
    public var holdDetent: Boolean by mutableStateOf(false)
    public var guarded: Boolean by mutableStateOf(false)
    public var appearance: String by mutableStateOf("System")
    public var medium: Boolean by mutableStateOf(false)
    /** Counts before [medium]. */
    public var contentHeight: Boolean by mutableStateOf(false)
    public var systemMaterial: Boolean by mutableStateOf(false)
    public var saved: Boolean by mutableStateOf(false)
    public var draft: String by mutableStateOf("")
    public var dismissals: Int by mutableStateOf(0)
        private set

    public fun dismiss() {
        visible = false
        dismissals++
    }

    public fun nextHeight() {
        val (wasMedium, wasContent) = medium to contentHeight
        medium = !wasMedium && !wasContent
        contentHeight = wasMedium
    }

    public fun nextAppearance() {
        appearance = when (appearance) { "System" -> "Light"; "Light" -> "Dark"; else -> "System" }
    }
}

/** Local synthetic state; no product command or network access. */
@Composable
internal fun SheetDemonstration(
    state: SheetDemonstrationState = remember { SheetDemonstrationState() },
    inspectHost: @Composable () -> Unit = {},
    inspectSheet: @Composable () -> Unit = {},
) {
    inspectHost()
    val callerColours = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    Row {
        TextButton(onClick = state::nextHeight) {
            Text(if (state.contentHeight) "Content height" else if (state.medium) "Medium height" else "Large height")
        }
        TextButton(onClick = state::nextAppearance) { Text("Appearance: ${state.appearance}") }
    }
    Row {
        TextButton(onClick = { state.holdDetent = !state.holdDetent }) {
            Text(if (state.holdDetent) "Open held" else "Open unlocked")
        }
        TextButton(onClick = { state.systemMaterial = !state.systemMaterial }) {
            Text(if (state.systemMaterial) "Glass" else "Opaque")
        }
    }
    Button(onClick = { state.saved = false; state.visible = true }) { Text("Show sheet") }
    if (state.dismissals > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sheet dismissed")
            Text("Dismissals: ${state.dismissals}")
        }
    }

    if (!state.visible) return
    val environment = rememberNativePresentationEnvironment { body ->
        val colours = when (state.appearance) { "Light" -> lightColorScheme(); "Dark" -> darkColorScheme(); else -> callerColours }
        PackagingPresentationTheme(colours, fontScale, body)
    }
    val background = if (state.systemMaterial) NativeSheetBackground.SystemMaterial else NativeSheetBackground.Opaque
    if (state.contentHeight) {
        NativeSheet(
            contentHeight = NativeSheetContentHeight(),
            onDismissRequest = state::dismiss,
            environment = environment,
            dismissGuarded = state.guarded,
            holdDetent = state.holdDetent,
            background = background,
        ) { SheetForm(state, inspectSheet) }
    } else {
        NativeSheet(
            onDismissRequest = state::dismiss,
            environment = environment,
            detent = if (state.medium) NativeSheetDetent.Medium else NativeSheetDetent.Large,
            dismissGuarded = state.guarded,
            holdDetent = state.holdDetent,
            background = background,
        ) { SheetForm(state, inspectSheet) }
    }
}

@Composable
private fun SheetForm(state: SheetDemonstrationState, inspectSheet: @Composable () -> Unit) {
    inspectSheet()
    // Provide both Android anchors even on tall screens.
    val height = if (state.medium) Modifier.fillMaxHeight(0.8f) else Modifier
    Column(height.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Text(if (state.saved) "Saved" else "Sheet form", style = MaterialTheme.typography.headlineSmall)
        TextButton(onClick = { state.holdDetent = !state.holdDetent }) {
            Text(if (state.holdDetent) "Release height" else "Hold height")
        }
        if (!state.saved) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = { state.draft = it },
                label = { Text("Draft") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
            Button(onClick = { state.saved = true; state.guarded = false }) { Text("Save example") }
        } else {
            Text("Your local example is complete.")
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Switch(
                checked = state.guarded,
                onCheckedChange = { state.guarded = it },
                modifier = Modifier.semantics { contentDescription = "Prevent dismissal" },
            )
            Text("Prevent dismissal")
        }
        TextButton(onClick = state::nextAppearance) { Text("Sheet appearance: ${state.appearance}") }
        TextButton(onClick = state::dismiss, enabled = !state.guarded && !state.holdDetent) { Text("Close sheet") }
    }
}
