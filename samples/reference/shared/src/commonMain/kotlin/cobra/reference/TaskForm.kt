package cobra.reference

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

internal sealed interface SaveProgress {
    data object Editing : SaveProgress
    data object Saving : SaveProgress
    data class Failed(val message: String) : SaveProgress
    data object Saved : SaveProgress
}

/** The values being edited and the rules for leaving them. */
class TaskForm internal constructor(private val original: TaskItem) {
    var title by Editable(original.title)
    var notes by Editable(original.notes)
    var dueDate by Editable(original.dueDate)

    var isChoosingDate by mutableStateOf(false)
        internal set
    var isAskingToDiscard by mutableStateOf(false)
        internal set
    internal var progress by mutableStateOf<SaveProgress>(SaveProgress.Editing)

    val isSaving: Boolean get() = progress == SaveProgress.Saving
    val isSaved: Boolean get() = progress == SaveProgress.Saved
    val error: String? get() = (progress as? SaveProgress.Failed)?.message
    internal val isLocked: Boolean get() = isSaving || isSaved

    val isChanged: Boolean
        get() = title != original.title || notes != original.notes || dueDate != original.dueDate

    /** An unchanged form can be left without a question. Nothing can be left while a save runs. */
    val canLeave: Boolean get() = !isLocked && !isChanged

    /** A save, the discard question and the date picker exclude each other. */
    internal val isFree: Boolean get() = !isLocked && !isAskingToDiscard && !isChoosingDate

    /** Call when leaving was refused. A running save refuses without a question. */
    fun askToDiscard() {
        if (isFree && isChanged) isAskingToDiscard = true
    }

    internal fun chooseDate() {
        if (isFree) isChoosingDate = true
    }

    /** Keeps its value while a save runs, because typing can arrive before the field is redrawn as disabled. */
    private inner class Editable<Value>(initial: Value) : ReadWriteProperty<TaskForm, Value> {
        private var value by mutableStateOf(initial)
        override fun getValue(thisRef: TaskForm, property: KProperty<*>): Value = value
        override fun setValue(thisRef: TaskForm, property: KProperty<*>, value: Value) {
            if (!isLocked) this.value = value
        }
    }

    internal fun edited() = original.copy(title = title.trim(), notes = notes.trim(), dueDate = dueDate)
}
