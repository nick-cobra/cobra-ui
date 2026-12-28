package cobra.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.LifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** Existing Android entry point over the shared Compose execution mechanism. */
class AndroidNav3NavigationHost<K : NavKey>(
    val identity: NavigationHostId,
    backStack: NavBackStack<K>,
    owner: LifecycleOwner,
    scope: CoroutineScope,
    onOutcome: (NavigationOutcome) -> Unit,
    resolve: (K) -> NavigationEntry?,
    key: (NavigationEntry) -> K,
) {
    internal val compose = ComposeNav3NavigationHost(identity, backStack, owner, scope, onOutcome, resolve, key)
    val visibleEntry: NavigationEntryAddress? get() = compose.visibleEntry
    val visibleEntries: StateFlow<NavigationEntryAddress?> get() = compose.visibleEntries
    fun execute(request: NavigationRequest) = compose.execute(request)
    fun onBack() = compose.onBack()
    fun retire() = compose.retire()
    fun entries(content: @Composable (K) -> Unit): List<NavEntry<K>> = compose.entries(content)
}
