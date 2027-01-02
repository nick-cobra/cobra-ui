package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

class PackagingGalleryState(tasks: PackagingTaskState) {
    constructor() : this(PackagingTaskState())
    var appearance by mutableStateOf("System")
        private set
    val confirmation = PackagingConfirmationState(tasks)
    val pickers = PackagingPickerState()
    val menus = PackagingMenuState(tasks)
    val sheet = SheetDemonstrationState()
    val stepFlow = StepFlowDemonstrationState()
    val adaptiveTheme = AdaptiveThemeDemoState()
    val actionGroup = ActionGroupDemonstrationState()
    val switches = SwitchDemonstrationState()
    val listSections = ListSectionDemonstrationState()
    val segmentedControls = SegmentedControlDemonstrationState()
    val buttons = ButtonDemonstrationState()

    fun nextAppearance() {
        appearance = when (appearance) { "System" -> "Light"; "Light" -> "Dark"; else -> "System" }
    }

    internal fun chooseAppearance(chosen: String) {
        appearance = chosen
    }
}

@Composable
internal fun GalleryContent(state: PackagingGalleryState, onAppearanceChanged: () -> Unit, onTaskRemoved: () -> Unit = {}) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Component gallery", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { state.nextAppearance(); onAppearanceChanged() }) {
                Text("Gallery appearance: ${state.appearance}")
            }
            Button(onClick = { state.confirmation.visible = true }) { Text("Show confirmation") }
            if (state.confirmation.taskCompleted) Text("Task completed")
            ConfirmationDemonstration(state.confirmation)
            SheetDemonstration(state.sheet)
            PickerDemonstration(state.pickers)
            MenuDemonstration(state.menus, onTaskRemoved)
            StepFlowDemonstration(state.stepFlow)
            AdaptiveThemeDemonstration(state.appearance, state.adaptiveTheme)
            TypographyDemonstration()
            SpacingDemonstration()
            ActionGroupDemonstration(state.actionGroup)
            SwitchDemonstration(state.switches)
            ListSectionDemonstration(state.listSections)
            IconDemonstration()
            SegmentedControlDemonstration(state.segmentedControls, state.appearance) {
                state.chooseAppearance(it)
                onAppearanceChanged()
            }
            ButtonDemonstration(state.buttons)
            GlassButtonTrial(state.appearance)
        }
    }
}

@Composable
internal fun TaskListContent(tasks: PackagingTaskState, sort: String = "Manual", onOpenTask: (String) -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Your tasks", style = MaterialTheme.typography.headlineSmall)
            for (id in tasks.ids(sort)) {
                Button(onClick = { onOpenTask(id) }, modifier = Modifier.testTag("task-row-$id")) {
                    Column {
                        Text(tasks.title(id))
                        Text(if (tasks.isCompleted(id)) "Completed" else "Open", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
