package cobra.reference

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import cobra.navigation.NavigationDestinationKey
import cobra.navigation.NavigationEntry
import cobra.navigation.NavigationEntryId
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

enum class ReferenceTab { Tasks, Account }

/** Everything that belongs to one signed-in account. A new sign-in always starts a new session. */
@OptIn(ExperimentalUuidApi::class)
class Session internal constructor(account: Account) {
    val id: String = Uuid.random().toString()
    val email: String = account.email

    var tasks by mutableStateOf(account.tasks)
        private set

    /** Unfinished forms by task. They outlive the screens, so a rebuilt screen shows what was typed. */
    private val forms = mutableStateMapOf<String, TaskForm>()

    /** The form of a task that is changed, being saved or failed. Otherwise a new form. */
    fun edit(taskId: String): TaskForm {
        forms[taskId]?.takeIf(TaskForm::isUnfinished)?.let { return it.apply { closeQuestions() } }
        return TaskForm(task(taskId)).also { forms[taskId] = it }
    }

    /** After "Discard". The form can no longer be saved, and the next edit starts again. */
    fun discard(form: TaskForm) {
        if (holds(form)) forms.remove(form.taskId)
    }

    internal fun holds(form: TaskForm): Boolean = forms[form.taskId] === form

    internal val isSaving: Boolean get() = forms.values.any(TaskForm::isSaving)

    private var shownTab by mutableStateOf(ReferenceTab.Tasks)

    /** For Android, where a form hides the tabs. A tap that lands before they are gone must not hide the form. */
    var selectedTab: ReferenceTab
        get() = shownTab
        set(value) { if (history.last().form == null) shownTab = value }

    /** The steps in the Tasks tab on Android, list first. The Android host changes this stack directly. */
    internal val history = NavBackStack(TaskRoute(
        NavigationEntry(NavigationEntryId("list"), NavigationDestinationKey(LIST), null), null, null,
    ))

    internal fun shows(form: TaskForm): Boolean = history.any { it.form === form }

    fun task(id: String): TaskItem = tasks.first { it.id == id }

    internal fun replace(task: TaskItem) {
        tasks = tasks.map { if (it.id == task.id) task else it }
    }

    internal fun newEntry(destination: String, taskId: String, parent: NavigationEntryId) = NavigationEntry(
        NavigationEntryId("$destination-${Uuid.random()}"), NavigationDestinationKey("$destination/$taskId"), parent,
    )

    /** The route for an entry the app asked a navigation host to open. */
    internal fun route(entry: NavigationEntry): TaskRoute {
        val (destination, taskId) = entry.destination.value.split('/', limit = 2)
        return TaskRoute(entry, taskId, if (destination == EDIT) edit(taskId) else null)
    }

    companion object {
        const val LIST = "list"
        const val DETAIL = "detail"
        const val EDIT = "edit"
    }
}

/** One opened step. An edit route carries its form. */
class TaskRoute internal constructor(
    internal val entry: NavigationEntry,
    val taskId: String?,
    val form: TaskForm?,
) : NavKey {
    val id: String get() = entry.id.value
    val destination: String get() = entry.destination.value
    val parentId: String? get() = entry.parentId?.value
}
