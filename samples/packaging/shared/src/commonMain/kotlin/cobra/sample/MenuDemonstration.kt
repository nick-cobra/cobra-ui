package cobra.sample

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.NativeMenuAnchor
import cobra.ui.NativeMenuItem

class PackagingMenuState(private val tasks: PackagingTaskState) {
    constructor() : this(PackagingTaskState())
    val firstTitle: String get() = tasks.title("task-a")
    val secondTitle: String get() = tasks.title("task-b")
    var sort by mutableStateOf("Manual")
        private set
    val secondTaskPresent: Boolean get() = tasks.contains("task-b")
    internal var expanded by mutableStateOf(false)
    internal var removalVisible by mutableStateOf(false)

    internal fun items() = listOf(
        NativeMenuItem("Manual", { sort = "Manual" }, id = "sort-manual", selected = sort == "Manual", testTag = "sort-manual", icon = SampleIcons.List),
        NativeMenuItem("Title", { sort = "Title" }, id = "sort-title", selected = sort == "Title", testTag = "sort-title", icon = SampleIcons.Letters),
        NativeMenuItem("Rename workspace", {}, id = "rename", enabled = false, icon = SampleIcons.Edit),
        NativeMenuItem(
            "Remove second task",
            { removalVisible = true },
            id = "remove-task-b",
            dividerBefore = true,
            destructive = true,
            enabled = secondTaskPresent,
            icon = SampleIcons.Delete,
        ),
    )

    internal fun removeSecondTask() {
        tasks.remove("task-b")
        removalVisible = false
    }
}

@Composable
internal fun MenuDemonstration(state: PackagingMenuState, onTaskRemoved: () -> Unit = {}) {
    Text("Sort: ${state.sort}")
    Text("First task: ${state.firstTitle}")
    Text("Second task: ${if (state.secondTaskPresent) "present" else "removed"}")
    NativeMenuAnchor(
        contentDescription = "Native menu",
        items = state.items(),
        selectedIndicator = { Text("✓", color = MaterialTheme.colorScheme.primary) },
        expanded = state.expanded,
        onExpandedChange = { state.expanded = it },
        nativeAccessibilityEnabled = true,
    ) {
        MenuDemonstrationTrigger(onClick = { state.expanded = true })
    }
    if (state.removalVisible) {
        NativeAlertDialog(
            title = "Remove second task?",
            text = "${state.secondTitle} will be removed from this local example.",
            confirm = NativeDialogAction("Remove", NativeDialogActionStyle.Destructive, onClick = { state.removeSecondTask(); onTaskRemoved() }),
            dismiss = NativeDialogAction("Cancel", NativeDialogActionStyle.Cancel) { state.removalVisible = false },
            onDismissRequest = { state.removalVisible = false },
        )
    }
}

@Composable
internal expect fun MenuDemonstrationTrigger(onClick: () -> Unit)
