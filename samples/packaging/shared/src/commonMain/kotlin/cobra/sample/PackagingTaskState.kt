package cobra.sample

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Local synthetic data owned by the consumer, never by the navigation library. */
class PackagingTaskState {
    private var titles by mutableStateOf(mapOf("task-a" to "Sketch onboarding", "task-b" to "Review example screens"))
    private var removed by mutableStateOf(emptySet<String>())
    private var completed by mutableStateOf(emptySet<String>())
    fun contains(taskId: String): Boolean = titles.containsKey(taskId) && taskId !in removed
    fun ids(sort: String): List<String> = titles.keys.filter(::contains).let { if (sort == "Title") it.sortedBy(::title) else it }
    fun isCompleted(taskId: String): Boolean = taskId in completed
    fun complete(taskId: String) { if (contains(taskId)) completed = completed + taskId }
    fun remove(taskId: String) { removed = removed + taskId }

    var lastSavedTitle by mutableStateOf<String?>(null)
        private set

    fun title(taskId: String): String = requireNotNull(titles[taskId])
    fun draft(taskId: String): PackagingTaskDraft = PackagingTaskDraft(taskId, title(taskId))

    fun save(draft: PackagingTaskDraft): Boolean {
        val title = draft.title.trim().takeIf(String::isNotEmpty) ?: return false
        if (!contains(draft.taskId)) return false
        titles = titles + (draft.taskId to title)
        draft.title = title
        draft.confirmExit = false
        lastSavedTitle = title
        return true
    }
}

class PackagingTaskDraft internal constructor(val taskId: String, initialTitle: String) {
    var title by mutableStateOf(initialTitle)
    var exitHeld by mutableStateOf(false)
    var childOpen by mutableStateOf(false)
    var confirmExit by mutableStateOf(false)
    val canSave: Boolean get() = title.isNotBlank()
    fun isDirty(tasks: PackagingTaskState): Boolean = title != tasks.title(taskId)

    fun requestExit(tasks: PackagingTaskState, deferred: Boolean): Boolean {
        if (childOpen) { childOpen = false; return false }
        if (exitHeld) return false
        if (!isDirty(tasks)) return true
        if (!deferred) confirmExit = true
        return false
    }

    fun releaseDeferredExit(tasks: PackagingTaskState) {
        if (!exitHeld && !childOpen && isDirty(tasks)) confirmExit = true
    }
}
