package cobra.reference

import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate

data class TaskItem(val id: String, val title: String, val notes: String, val dueDate: LocalDate)

class Account(val email: String, val tasks: List<TaskItem>)

/** What a real app would send to its server. Tests supply their own to hold and release each call. */
interface ReferenceService {
    /** Returns the matching account, or null when the email and password do not match one. */
    suspend fun signIn(email: String, password: String): Account?

    /** Returns false when the save is refused. */
    suspend fun save(task: TaskItem): Boolean
}

/** Answers from memory after a fixed time, and keeps saved tasks until the app closes. It makes no network requests. */
class FakeReferenceService(private val delayMilliseconds: Long = DEFAULT_DELAY_MILLISECONDS) : ReferenceService {
    private val saved = mutableMapOf<String, TaskItem>()

    override suspend fun signIn(email: String, password: String): Account? {
        delay(delayMilliseconds)
        val known = accounts[email.trim().lowercase()]?.takeIf { it.password == password } ?: return null
        return Account(known.account.email, known.account.tasks.map { saved[it.id] ?: it })
    }

    override suspend fun save(task: TaskItem): Boolean {
        delay(delayMilliseconds)
        if (task.title == FAILING_TITLE) return false
        saved[task.id] = task
        return true
    }

    companion object {
        const val DEFAULT_DELAY_MILLISECONDS = 1_500L

        /** Saving a task with this title always fails, so the error can be shown. */
        const val FAILING_TITLE = "Fail to save"
    }
}

private class Credentials(val password: String, val account: Account)

private val accounts = listOf(
    Credentials("garden-42", Account("alex@example.com", listOf(
        TaskItem("alex-1", "Water the garden", "Start with the tomatoes.", LocalDate(2027, 3, 12)),
        TaskItem("alex-2", "Book the community hall", "Ask for the small room.", LocalDate(2027, 3, 18)),
        TaskItem("alex-3", "Return library books", "", LocalDate(2027, 4, 2)),
    ))),
    Credentials("harbour-17", Account("sam@example.com", listOf(
        TaskItem("sam-1", "Repair the bicycle", "The back brake is loose.", LocalDate(2027, 3, 9)),
        TaskItem("sam-2", "Plan the harbour walk", "Check the tide times.", LocalDate(2027, 3, 27)),
    ))),
).associateBy { it.account.email }
