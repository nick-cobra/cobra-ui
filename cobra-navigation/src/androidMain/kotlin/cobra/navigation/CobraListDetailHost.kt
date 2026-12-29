package cobra.navigation

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.uuid.Uuid

/**
 * Shows a list beside the detail of its selected item, or one of them at a time when there is no room for both.
 * Draw it with [CobraListDetail].
 *
 * The app owns [backStack], and saves it if the pages must survive a new activity. The first entry is the list,
 * the second is the detail, and later ones are pages above the detail. While the host is in use, change the stack
 * only through the host. Construct and call it on the main thread, and call [retire] when it leaves the composition.
 *
 * @param scope runs on the main thread, as `rememberCoroutineScope()` does. The host calls the app from it.
 * @param resolve gives the entry that a key of the stack stands for.
 * @param key makes the key of a new entry. The entry's destination is the one that [select] got.
 * @param mayLeaveDetail asks whether the visible page may close, because another item was selected. Call the
 *   function once with the answer, at once or later. Back does not ask here: use a Back handler on the page.
 * @param onSelectionChange gets the entry of the new detail, or null after Back to the list.
 */
class CobraListDetailHost<K : NavKey>(
    identity: NavigationHostId,
    private val backStack: NavBackStack<K>,
    owner: LifecycleOwner,
    private val scope: CoroutineScope,
    private val resolve: (K) -> NavigationEntry?,
    key: (NavigationEntry) -> K,
    private val mayLeaveDetail: (NavigationEntryAddress, (Boolean) -> Unit) -> Unit = { _, answer -> answer(true) },
    private val onSelectionChange: (NavigationEntry?) -> Unit = {},
    onOutcome: (NavigationOutcome) -> Unit = {},
) {
    private class Question(val detail: NavigationEntryId, val destination: NavigationDestinationKey) {
        var isAllowed = false
    }

    private var question: Question? = null
    private var changes: Job? = null
    private val layouts = mutableListOf<Pair<Any, Boolean>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingLayoutClear: Runnable? = null

    /** Opens and closes pages above the detail. */
    val navigation = AndroidNav3NavigationHost(identity, backStack, owner, scope, onOutcome, resolve, key)

    /** True while [CobraListDetail] has room for the list and the detail. The detail needs no Back button then. */
    var showsListAndDetail: Boolean by mutableStateOf(false)
        internal set

    /** The entry of the open detail. A composable that reads it follows its changes. */
    val selection: NavigationEntry? get() = backStack.getOrNull(1)?.let(resolve)

    init {
        // A page can be shown again in the middle of a report to the app, so the next one opens after it.
        navigation.compose.onPageShown = {
            if (question?.isAllowed == true) scope.launch { yield(); openAllowed() }
        }
        navigation.compose.onRetired = {
            question = null
            changes?.cancel()
            cancelPendingLayoutClear()
            layouts.clear()
            showsListAndDetail = false
        }
        var last = selection
        // Another host can have taken the stack already, from a report of the one before.
        if (navigation.compose.isLive) changes = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            snapshotFlow { selection }.collect { selected ->
                if (question?.detail != selected?.id) question = null
                if (selected != last && navigation.compose.isLive) {
                    last = selected
                    onSelectionChange(selected)
                }
            }
        }
    }

    /**
     * Opens the detail of an item. Does nothing when that item is already open, while an earlier call still waits
     * for the answer of `mayLeaveDetail`, or while a page opens or closes.
     */
    fun select(destination: NavigationDestinationKey) {
        val visible = navigation.visibleEntry ?: return
        val detail = selection ?: return open(destination)
        if (detail.destination == destination || question?.detail == detail.id) return
        val asked = Question(detail.id, destination)
        question = asked
        mayLeaveDetail(visible) { allowed ->
            if (question === asked && !asked.isAllowed) {
                if (allowed) {
                    asked.isAllowed = true
                    openAllowed()
                } else question = null
            }
        }
    }

    /** Ends the host. A later answer or call does nothing. */
    fun retire() = navigation.retire()

    internal fun updateLayout(token: Any, wide: Boolean) {
        if (!navigation.compose.isLive) {
            cancelPendingLayoutClear()
            layouts.clear()
            showsListAndDetail = false
            return
        }
        val index = layouts.indexOfFirst { it.first === token }
        if (index >= 0 && layouts[index].second == wide) {
            if (wide) {
                cancelPendingLayoutClear()
                showsListAndDetail = true
            }
            return
        }
        cancelPendingLayoutClear()
        if (index >= 0) layouts.removeAt(index)
        layouts.add(token to wide)
        showsListAndDetail = wide
    }

    internal fun ensureLayout(token: Any, wide: Boolean) {
        if (layouts.none { it.first === token }) updateLayout(token, wide)
    }

    internal fun clearLayout(token: Any) {
        layouts.removeAll { it.first === token }
        if (!navigation.compose.isLive) {
            cancelPendingLayoutClear()
            showsListAndDetail = false
            return
        }
        if (layouts.lastOrNull()?.second == true) {
            cancelPendingLayoutClear()
            showsListAndDetail = true
            return
        }
        if (!showsListAndDetail || pendingLayoutClear != null) return
        // Wait until the current frame's measure and layout passes finish across all views before clearing,
        // so moving CobraListDetail into a subcomposition (such as BoxWithConstraints) never dips to false.
        val clear = Runnable {
            pendingLayoutClear = null
            showsListAndDetail = navigation.compose.isLive && layouts.lastOrNull()?.second == true
        }
        pendingLayoutClear = clear
        mainHandler.post(clear)
    }

    private fun cancelPendingLayoutClear() {
        pendingLayoutClear?.let(mainHandler::removeCallbacks)
        pendingLayoutClear = null
    }

    private fun openAllowed() {
        val allowed = question?.takeIf { it.isAllowed } ?: return
        if (selection?.id != allowed.detail) question = null
        else if (navigation.visibleEntry != null) {
            question = null
            open(allowed.destination)
        }
    }

    private fun open(destination: NavigationDestinationKey) {
        val source = navigation.visibleEntry ?: return
        val root = navigation.compose.stackEntries.first() ?: return
        navigation.execute(NavigationRequest(
            NavigationRequestIdentity(source, NavigationOperationId(Uuid.random().toString())),
            NavigationOperation.ReplaceAboveRoot(
                NavigationEntry(NavigationEntryId(Uuid.random().toString()), destination, root.id)
            ),
        ))
    }
}
