package cobra.reference

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import cobra.ui.createCobraUIContentController
import platform.UIKit.UIViewController

private fun controller(content: @Composable () -> Unit): UIViewController = createCobraUIContentController {
    ReferenceTheme { Surface(Modifier.fillMaxSize(), content = content) }
}

fun createSignInController(state: ReferenceState) = controller { SignInScreen(state) }

fun createAccountController(state: ReferenceState, session: Session) = controller { AccountScreen(state, session) }

fun createTaskListController(session: Session, onOpen: (String) -> Unit) =
    controller { TaskListScreen(session, onOpen) }

fun createTaskDetailController(session: Session, taskId: String, onEdit: () -> Unit) =
    controller { TaskDetailScreen(session, taskId, onEdit) }

fun createEditTaskController(
    form: TaskForm,
    onSave: () -> Unit,
    onSaved: () -> Unit,
    onDiscard: () -> Unit,
    onChooseDate: () -> Unit,
) = controller {
    if (form.isSaved) LaunchedEffect(Unit) { onSaved() }
    EditTaskScreen(form, onSave = onSave, onDiscard = onDiscard, onChooseDate = onChooseDate)
}
