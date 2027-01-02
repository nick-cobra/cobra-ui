package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cobra.ui.LocalNativeStepSheetChrome
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDatePickerContent
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.NativeDismissResult
import cobra.ui.NativePickerLabels
import cobra.ui.NativeSheetBackground
import cobra.ui.NativeSheetContentHeight
import cobra.ui.NativeSheetDetent
import cobra.ui.NativeStepPresentation
import cobra.ui.NativeStepSheet
import cobra.ui.NativeTimePickerContent
import cobra.ui.nativeStepSheetHostsSteps
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

internal const val STEP_FLOW_SHEET_TAG = "step-flow-sheet"

internal enum class FlowStep(val title: String) { Lists("Lists"), Items("Items"), Date("Item date"), Time("Item time") }

/** The caller owns the stack, the draft and the decision about every request to leave. */
public class StepFlowDemonstrationState {
    internal val steps = mutableStateListOf(FlowStep.Lists)
    internal var composed: Boolean by mutableStateOf(false)
    internal var presented: Boolean by mutableStateOf(false)
    internal var confirming: Boolean by mutableStateOf(false)
    public var fullScreen: Boolean by mutableStateOf(false)
    public var contentHeight: Boolean by mutableStateOf(false)
    public var systemMaterial: Boolean by mutableStateOf(false)
    public var guarded: Boolean by mutableStateOf(false)
    public var draft: String by mutableStateOf("")
    public var date: LocalDate? by mutableStateOf(LocalDate(2026, 7, 14))
    public var time: LocalTime by mutableStateOf(LocalTime(18, 0))

    /** Completions reported by the library since the sample started. */
    public var closed: Int by mutableStateOf(0)
        private set

    internal fun nextStyle() {
        val (wasFull, wasContent) = fullScreen to contentHeight
        fullScreen = !wasFull && !wasContent
        contentHeight = wasFull
    }

    internal fun open() {
        steps.clear()
        steps.add(FlowStep.Lists)
        draft = ""
        guarded = false
        confirming = false
        composed = true
        presented = true
    }

    internal fun back() {
        if (steps.size > 1) steps.removeAt(steps.lastIndex)
    }

    /** A dirty draft is kept until the person chooses, so the request is refused meanwhile. */
    internal fun requestClose(): NativeDismissResult {
        if (draft.isNotEmpty()) {
            confirming = true
            return NativeDismissResult.Refused
        }
        presented = false
        return NativeDismissResult.Accepted
    }

    internal fun dismissed() {
        closed++
        presented = false
        // Android has already hidden a swiped sheet: keep the flow while the choice is open.
        if (!confirming) composed = false
    }

    internal fun keepEditing() {
        confirming = false
        presented = true
    }

    internal fun discard() {
        confirming = false
        draft = ""
        if (presented) presented = false else composed = false
    }
}

/** A two-step "Lists → Items" flow with a local draft, with no product command or network access. */
@Composable
internal fun StepFlowDemonstration(
    state: StepFlowDemonstrationState,
    inspectItems: @Composable () -> Unit = {},
) {
    val colours = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    TextButton(onClick = state::nextStyle) {
        val style = if (state.contentHeight) "Content height" else if (state.fullScreen) "Full screen" else "Sheet"
        Text("Step flow style: $style")
    }
    TextButton(onClick = { state.systemMaterial = !state.systemMaterial }) {
        Text(if (state.systemMaterial) "Step flow material: System glass" else "Step flow material: Opaque")
    }
    Button(onClick = state::open) { Text("Show step flow") }
    Text("Step flow closed: ${state.closed}")
    if (!state.composed) return

    // A UIKit alert must come from the presented step; Material's can stay with the caller.
    if (!nativeStepSheetHostsSteps && state.confirming) DiscardConfirmation(state)
    val environment = rememberNativePresentationEnvironment { body -> PackagingPresentationTheme(colours, fontScale, body) }
    val background = if (state.systemMaterial) NativeSheetBackground.SystemMaterial else NativeSheetBackground.Opaque
    val modifier = Modifier.testTag(STEP_FLOW_SHEET_TAG)
    val content = @Composable { step: FlowStep ->
        if (step == FlowStep.Items) inspectItems()
        FlowStepContent(state, step)
        if (nativeStepSheetHostsSteps && state.confirming && step == state.steps.last()) DiscardConfirmation(state)
    }
    if (state.contentHeight) {
        NativeStepSheet(
            contentHeight = NativeSheetContentHeight(),
            steps = state.steps,
            onBackRequested = state::back,
            stepTitle = { it.title },
            onDismissRequest = state::requestClose,
            dismissButtonTitle = "Close flow",
            environment = environment,
            dismissGuarded = state.guarded,
            confirmBeforeDismiss = state.draft.isNotEmpty(),
            onDismissAttempt = { state.confirming = true },
            presented = state.presented,
            onDismissed = state::dismissed,
            modifier = modifier,
            background = background,
            stepContent = content,
        )
    } else {
        NativeStepSheet(
            steps = state.steps,
            onBackRequested = state::back,
            stepTitle = { it.title },
            onDismissRequest = state::requestClose,
            dismissButtonTitle = "Close flow",
            environment = environment,
            presentation = if (state.fullScreen) {
                NativeStepPresentation.FullScreen
            } else {
                NativeStepPresentation.Sheet(NativeSheetDetent.Large)
            },
            dismissGuarded = state.guarded,
            confirmBeforeDismiss = state.draft.isNotEmpty(),
            onDismissAttempt = { state.confirming = true },
            presented = state.presented,
            onDismissed = state::dismissed,
            modifier = modifier,
            background = background,
            stepContent = content,
        )
    }
}

@Composable
private fun DiscardConfirmation(state: StepFlowDemonstrationState) {
    NativeAlertDialog(
        title = "Discard draft?",
        text = "Your new item has not been saved.",
        confirm = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive, onClick = state::discard),
        dismiss = NativeDialogAction("Keep editing", NativeDialogActionStyle.Cancel, onClick = state::keepEditing),
        onDismissRequest = state::keepEditing,
    )
}

@Composable
private fun FlowStepContent(state: StepFlowDemonstrationState, step: FlowStep) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!LocalNativeStepSheetChrome.current) StepFlowBar(state)
        when (step) {
            FlowStep.Lists -> {
                Text("Choose a list to add to.")
                Button(onClick = { state.steps.add(FlowStep.Items) }) { Text("Open weekend list") }
            }
            FlowStep.Items -> ItemsStep(state)
            FlowStep.Date -> NativeDatePickerContent(
                initial = state.date,
                labels = StepFlowPickerLabels,
                clearActionLabel = "Clear date",
                onClear = { state.date = null; state.back() },
                onPicked = { state.date = it; state.back() },
            )
            FlowStep.Time -> NativeTimePickerContent(
                initial = state.time,
                labels = StepFlowPickerLabels,
                onPicked = { state.time = it; state.back() },
            )
        }
    }
}

@Composable
private fun ItemsStep(state: StepFlowDemonstrationState) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = state.draft,
        onValueChange = { state.draft = it },
        label = { Text("New item") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Switch(
            checked = state.guarded,
            onCheckedChange = { state.guarded = it },
            modifier = Modifier.semantics { contentDescription = "Guard step flow" },
        )
        Text("Guard step flow")
    }
    Text("Item date: ${state.date ?: "Not set"}")
    TextButton(onClick = { state.steps.add(FlowStep.Date) }) { Text("Pick item date") }
    Text("Item time: ${state.time}")
    TextButton(onClick = { state.steps.add(FlowStep.Time) }) { Text("Pick item time") }
}

/** Android draws no step bar, so the content supplies Back and Close and intercepts the system Back. */
@Composable
private fun StepFlowBar(state: StepFlowDemonstrationState) {
    StepFlowBackHandler(enabled = state.steps.size > 1 || state.guarded) {
        if (!state.guarded) state.back()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.steps.size > 1) {
            TextButton(onClick = state::back, enabled = !state.guarded) { Text("Back") }
        }
        TextButton(onClick = { state.requestClose() }, enabled = !state.guarded) { Text("Close flow") }
    }
    Text(state.steps.last().title, style = MaterialTheme.typography.headlineSmall)
}

private val StepFlowPickerLabels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

@Composable
internal expect fun StepFlowBackHandler(enabled: Boolean, onBack: () -> Unit)
