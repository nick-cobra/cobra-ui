package cobra.reference

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The one owner of the account, tasks, form values and any running sign-in or save. The Android
 * Application or the iOS App holds it, so it outlives every screen that shows it. Use it on the main
 * thread.
 */
class ReferenceState(
    private val service: ReferenceService,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    var signInForm by mutableStateOf(SignInForm())
        private set

    private val currentSession = MutableStateFlow<Session?>(null)

    /** Null while nobody is signed in. */
    val session: StateFlow<Session?> = currentSession.asStateFlow()

    fun signIn() {
        val form = signInForm
        if (form.isRunning || currentSession.value != null) return
        form.error = null
        form.isRunning = true
        scope.launch {
            val account = service.signIn(form.email, form.password.text.toString())
            form.isRunning = false
            if (account == null) {
                form.error = "That email and password do not match. Check them and try again."
            } else {
                signInForm = SignInForm()
                currentSession.value = Session(account)
            }
        }
    }

    /** Dropping the session drops its tasks, form values and Android history with it. */
    fun signOut() {
        if (currentSession.value?.isSaving == true) return
        currentSession.value = null
    }

    /**
     * Only a form that the current session holds can be saved. No screen, rebuilt or not, could show the
     * progress of another one.
     */
    fun save(session: Session, form: TaskForm) {
        if (session !== currentSession.value || !session.holds(form) || !form.isFree) return
        val task = form.edited()
        if (task.title.isEmpty()) {
            form.progress = SaveProgress.Failed("Enter a title before saving.")
            return
        }
        form.progress = SaveProgress.Saving
        scope.launch {
            if (service.save(task)) {
                session.replace(task)
                form.progress = SaveProgress.Saved
                session.discard(form)
            } else {
                form.progress = SaveProgress.Failed("The task was not saved. Check the title and try again.")
            }
        }
    }
}

class SignInForm {
    private var typedEmail by mutableStateOf("")

    /** Typing can arrive before the field is redrawn as disabled, so a running sign-in keeps its values. */
    var email: String
        get() = typedEmail
        set(value) { if (!isRunning) typedEmail = value }

    /** The secure field edits this directly, so its text and cursor survive a rebuilt screen. */
    val password = TextFieldState()
    var isRunning by mutableStateOf(false)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
}
