package cobra.sample

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle

@Composable
internal fun TaskNavigationContent(
    taskId: String,
    tasks: PackagingTaskState,
    draft: PackagingTaskDraft?,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDraftChange: () -> Unit,
) {
    Surface(Modifier.fillMaxSize().testTag("task-content")) {
        Column(Modifier.fillMaxWidth().safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(24.dp)) {
            if (draft == null) {
                Text(tasks.title(taskId), style = MaterialTheme.typography.headlineSmall)
                Text(if (tasks.isCompleted(taskId)) "Completed" else "Open")
                Button(onClick = onEdit) { Text("Edit") }
            } else {
                OutlinedTextField(
                    value = draft.title, onValueChange = { draft.title = it; onDraftChange() },
                    label = { Text("Task title") }, modifier = Modifier.fillMaxWidth(),
                )
                Text(if (draft.isDirty(tasks)) "Unsaved changes" else "No changes")
                Text("Demonstration controls", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    value = draft.exitHeld, role = Role.Switch, onValueChange = { draft.exitHeld = it },
                )) {
                    Text("Prevent exit", Modifier.weight(1f))
                    Switch(checked = draft.exitHeld, onCheckedChange = null)
                }
                if (draft.childOpen) {
                    Text("Inner options open")
                    Button(onClick = { draft.childOpen = false }) { Text("Close options") }
                } else {
                    Button(onClick = { draft.childOpen = true }) { Text("Open inner options") }
                }
                // The containing platform supplies the editor's native Save and Cancel chrome.
                if (draft.confirmExit) {
                    NativeAlertDialog(
                        title = "Save changes?",
                        text = "This task has unsaved changes.",
                        confirm = NativeDialogAction("Save", enabled = draft.canSave, onClick = onSave),
                        additional = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive, onClick = onDiscard),
                        dismiss = NativeDialogAction("Keep editing", NativeDialogActionStyle.Cancel) { draft.confirmExit = false },
                        onDismissRequest = { draft.confirmExit = false },
                    )
                }
            }
        }
    }
}
