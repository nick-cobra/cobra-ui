package cobra.reference

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Reports the signed-in session to SwiftUI now and on every change. Call the result to stop. */
fun ReferenceState.watchSession(onChange: (Session?) -> Unit): () -> Unit {
    val scope = CoroutineScope(Dispatchers.Main.immediate)
    scope.launch { session.collect { onChange(it) } }
    return { scope.cancel() }
}

/** Swift cannot use Kotlin default arguments, so this supplies the main-thread scope. */
fun createReferenceState(service: ReferenceService) = ReferenceState(service)

val ReferenceState.currentSession: Session? get() = session.value
