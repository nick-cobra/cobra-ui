package cobra.reference

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import cobra.navigation.CobraPage
import cobra.ui.createCobraUIContentController
import platform.UIKit.UIViewController

fun createSignInController(state: ReferenceState): UIViewController = controller { SignInScreen(state) }

/** The pages of the signed-in app. `CobraTabStacks` asks for each one by its destination when it opens. */
class ReferencePages(private val state: ReferenceState, private val session: Session) {
    fun page(destination: String, open: (String) -> Unit, close: () -> Unit): CobraPage {
        val taskId = destination.substringAfter('/')
        return when (destination.substringBefore('/')) {
            "tasks" -> CobraPage("Tasks", controller { TaskListScreen(session, onOpen = { open("task/$it") }) })
            "account" -> CobraPage("Account", controller { AccountScreen(state, session) })
            "task" -> CobraPage(
                "Task detail", controller { TaskDetailScreen(session, taskId, onEdit = { open("edit/$taskId") }) },
            )
            "edit" -> editPage(session.edit(taskId), close)
            else -> error("No page for $destination")
        }
    }

    private fun editPage(form: TaskForm, close: () -> Unit) = CobraPage(
        title = "Edit task",
        controller = controller {
            if (form.isSaved) LaunchedEffect(Unit) { close() }
            EditTaskScreen(
                form, onSave = { state.save(session, form) },
                onDiscard = { session.discard(form); close() },
                onChooseDate = form::chooseDate,
            )
        },
        mayClose = { form.canLeave },
        askToClose = form::askToDiscard,
    )
}

private fun controller(content: @Composable () -> Unit): UIViewController = createCobraUIContentController {
    ReferenceTheme { Surface(Modifier.fillMaxSize(), content = content) }
}
