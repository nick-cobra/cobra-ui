package cobra.reference

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDatePickerSheet
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.NativePickerLabels
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

@Composable
internal fun TaskListScreen(session: Session, onOpen: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        items(session.tasks, key = TaskItem::id) { task ->
            ListItem(
                modifier = Modifier.clickable { onOpen(task.id) },
                supportingContent = { Text("Due ${task.dueDate.spoken()}") },
            ) { Text(task.title) }
            HorizontalDivider()
        }
    }
}

@Composable
internal fun TaskDetailScreen(session: Session, taskId: String, onEdit: () -> Unit) {
    val task = session.task(taskId)
    FormColumn {
        Text(task.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text("Due ${task.dueDate.spoken()}")
        Text(task.notes.ifEmpty { "No notes" })
        Button(onEdit, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit") }
    }
}

/** The host decides how to leave. This screen shows the form and asks the discard question. */
@Composable
internal fun EditTaskScreen(
    form: TaskForm,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onChooseDate: () -> Unit,
) {
    FormColumn {
        OutlinedTextField(
            value = form.title, onValueChange = { form.title = it },
            modifier = Modifier.fillMaxWidth(), enabled = !form.isLocked, singleLine = true,
            label = { Text("Title") },
        )
        OutlinedTextField(
            value = form.notes, onValueChange = { form.notes = it },
            modifier = Modifier.fillMaxWidth(), enabled = !form.isLocked, minLines = 5,
            label = { Text("Notes") },
        )
        SecondaryButton("Due date: ${form.dueDate.spoken()}", isEnabled = !form.isLocked, onClick = onChooseDate)
        SubmitButton(
            "Save", "Saving", hint = "A task needs a title.",
            form.isSaving, form.error, isEnabled = !form.isLocked, onClick = onSave,
        )
    }
    if (form.isChoosingDate) {
        NativeDatePickerSheet(
            title = "Due date",
            initial = form.dueDate,
            environment = rememberNativePresentationEnvironment { body -> ReferenceTheme(body) },
            labels = NativePickerLabels(confirm = "Choose", cancel = "Cancel", done = "Done"),
            onPicked = { form.dueDate = it; form.isChoosingDate = false },
            onDismissRequest = { form.isChoosingDate = false },
        )
    }
    if (form.isAskingToDiscard) {
        val keepEditing = { form.isAskingToDiscard = false }
        NativeAlertDialog(
            title = "Discard changes?",
            text = "Your changes to this task have not been saved.",
            confirm = NativeDialogAction("Keep editing", onClick = keepEditing),
            dismiss = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive) {
                form.isAskingToDiscard = false
                onDiscard()
            },
            onDismissRequest = keepEditing,
        )
    }
}

private val monthNames = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

private fun LocalDate.spoken() = "$day ${monthNames[month.number - 1]} $year"
