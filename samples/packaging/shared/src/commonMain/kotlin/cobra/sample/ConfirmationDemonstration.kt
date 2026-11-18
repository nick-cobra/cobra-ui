package cobra.sample

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle

class PackagingConfirmationState(private val tasks: PackagingTaskState) {
    constructor() : this(PackagingTaskState())
    var visible by mutableStateOf(false)
    val taskCompleted: Boolean get() = tasks.isCompleted("task-a")
    val currentTitle: String get() = tasks.title("task-a")

    fun complete() {
        tasks.complete("task-a")
        visible = false
    }
}

@Composable
internal fun ConfirmationDemonstration(state: PackagingConfirmationState) {
    if (state.visible) {
        NativeAlertDialog(
            title = "Complete task?",
            text = "${state.currentTitle} will be marked complete in this local example.",
            confirm = NativeDialogAction("Complete", onClick = state::complete),
            dismiss = NativeDialogAction("Cancel", NativeDialogActionStyle.Cancel) { state.visible = false },
            onDismissRequest = { state.visible = false },
        )
    }
}
