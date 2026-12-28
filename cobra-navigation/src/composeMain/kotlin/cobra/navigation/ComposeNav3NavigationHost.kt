package cobra.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

/**
 * Executes admitted operations on the very same stack supplied to a single-pane NavDisplay.
 * The caller owns keys, persistence, exit policy and entry decorators. Build display entries with
 * [entries]: its rendered lifecycle, rather than a list mutation, acknowledges settled navigation.
 * Construct and call on the main thread, and [retire] when the containing host leaves composition.
 * Callers issue a fresh mount for every host lifetime, including after explicit retirement.
 */
class ComposeNav3NavigationHost<K : NavKey>(
    val identity: NavigationHostId,
    private val backStack: NavBackStack<K>,
    private val owner: LifecycleOwner,
    scope: CoroutineScope,
    private val onOutcome: (NavigationOutcome) -> Unit,
    private val resolve: (K) -> NavigationEntry?,
    private val key: (NavigationEntry) -> K,
) {
    private val bound = IdentityTable<K, NavigationEntry>()
    private val rendered = IdentityTable<K, RenderedEntry>()
    private val usedEntries = mutableSetOf<NavigationEntryId>()
    private val usedRequests = mutableSetOf<NavigationRequestIdentity>()
    private var retired = false
    private var applying = false
    private var pending: Pending<K>? = null
    private var collection: Job? = null
    private val visibleState = MutableStateFlow<NavigationEntryAddress?>(null)

    /** Runs each time a settled page is on screen. Do not change the stack in it at once. */
    internal var onPageShown: () -> Unit = {}

    /** Runs once when this host ends: by [retire], with its owner, or because another host took the stack. */
    internal var onRetired: () -> Unit = {}

    /** The entries of the stack, from the root up. Null for a key that the app cannot resolve. */
    internal val stackEntries: List<NavigationEntry?> get() = backStack.map(resolve)
    internal val isLive: Boolean get() = live()

    /** Settled visibility observed from the actual rendered entry and containing lifecycle. */
    val visibleEntries: StateFlow<NavigationEntryAddress?> = visibleState.asStateFlow()
    private val ownerObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_DESTROY) retire() else reconcile()
    }

    init {
        require(owner.lifecycle.currentState != Lifecycle.State.DESTROYED) { "Install at a live containing owner" }
        require(owners[backStack]?.identity?.mountId != identity.mountId) { "An active successor needs a fresh mount" }
        val initial = backStack.map { requireNotNull(resolve(it)) { "Every key needs an opaque entry" } }
        require(initial.isNotEmpty() && initial.first().parentId == null) { "Install at a rooted stack" }
        require(initial.map { it.id }.distinct().size == initial.size) { "Entry lifetimes must be unique" }
        require(initial.zipWithNext().all { (parent, child) -> child.parentId == parent.id }) {
            "Entries must name their exact parent"
        }
        backStack.forEachIndexed { index, value -> bound[value] = initial[index] }
        usedEntries.addAll(initial.map { it.id })
        // Caller resolution can admit another host while this candidate resolves its keys.
        require(owners[backStack]?.identity?.mountId != identity.mountId) { "An active successor needs a fresh mount" }
        val previous = owners.put(backStack, this)
        previous?.retire()
        owner.lifecycle.addObserver(ownerObserver)
        if (!retired) collection = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            snapshotFlow { backStack.toList() }.collect { reconcile() }
        }
    }

    /** The actual resumed top entry, or null while hidden, transitioning or retired. */
    val visibleEntry: NavigationEntryAddress?
        get() {
            if (applying || pending != null) return null
            val actual = backStack.lastOrNull() ?: return null
            if (!resumed(actual)) return null
            val description = resolve(actual) ?: return null
            if (bound[actual] != description) return null
            return NavigationEntryAddress(identity, description.id).takeIf {
                !applying && pending == null && backStack.lastOrNull() === actual && resumed(actual)
            }
        }

    fun execute(request: NavigationRequest) = execute(request, allowTransitioningSource = false)

    /**
     * Supply to NavDisplay after the caller's exit policy permits its completed Back gesture. It can be
     * called while a page is still opening or closing. That operation then ends as Cancelled, and the
     * pop follows at once. Without a known parent to return to, the pending operation continues.
     */
    fun onBack() {
        if (!active() || applying) return
        val replaced = pending
        if (replaced != null) {
            if (!canPop(replaced.expected, replaced)) return
            finish(NavigationOutcome.Cancelled(replaced.request.identity))
            // The outcome callback may have changed the stack or an entry, retired this host or called onBack().
            if (!canPop(replaced.expected, null)) return
        }
        val current = backStack.lastOrNull()?.let(resolve) ?: return
        val parent = backStack.getOrNull(backStack.lastIndex - 1)?.let(resolve) ?: return
        execute(NavigationRequest(
            NavigationRequestIdentity(NavigationEntryAddress(identity, current.id),
                NavigationOperationId(Uuid.random().toString())),
            NavigationOperation.Pop(parent.id),
        ), allowTransitioningSource = true, allowUndrawnSource = replaced != null)
    }

    /** True when the stack is still [expected], [operation] is pending and the top entry names its known parent. */
    private fun canPop(expected: List<K>, operation: Pending<K>?): Boolean {
        fun unchanged() = active() && !applying && pending === operation && same(expected, backStack)
        if (expected.size < 2 || !unchanged()) return false
        val (parentKey, sourceKey) = expected.takeLast(2)
        val parent = resolve(parentKey) ?: return false
        val source = resolve(sourceKey) ?: return false
        return unchanged() && bound[parentKey] == parent && bound[sourceKey] == source && source.parentId == parent.id
    }

    private fun execute(
        request: NavigationRequest,
        allowTransitioningSource: Boolean,
        allowUndrawnSource: Boolean = false,
    ) {
        if (!active() || applying || pending != null || request.identity in usedRequests) {
            onOutcome(NavigationOutcome.Rejected(request.identity))
            return
        }
        val before = backStack.toList()
        val source = before.lastOrNull()
        val current = source?.let(resolve)
        if (!active() || pending != null || source == null || current == null ||
            request.identity in usedRequests || bound[source] != current ||
            request.identity.source != NavigationEntryAddress(identity, current.id) ||
            (!resumed(source) && !allowUndrawnSource && !(allowTransitioningSource && rendered.containsKey(source)))
        ) {
            onOutcome(NavigationOutcome.Rejected(request.identity))
            return
        }
        val target = when (val operation = request.operation) {
            is NavigationOperation.Push -> operation.entry.takeIf { it.parentId == current.id && it.id !in usedEntries }
            is NavigationOperation.Replace -> operation.entry.takeIf {
                before.size > 1 && it.parentId == current.parentId && it.id !in usedEntries
            }
            is NavigationOperation.ReplaceAboveRoot -> operation.entry.takeIf {
                val root = resolve(before.first())
                root != null && bound[before.first()] == root && it.parentId == root.id && it.id !in usedEntries
            }
            is NavigationOperation.Pop -> before.getOrNull(before.lastIndex - 1)?.let(resolve)
                ?.takeIf { it.id == operation.parentId && current.parentId == it.id }
        }
        if (target == null) {
            onOutcome(NavigationOutcome.Rejected(request.identity))
            return
        }
        // The app's callbacks below can change the root as well as the top entry.
        fun keepsParent() = request.operation !is NavigationOperation.ReplaceAboveRoot ||
            resolve(before.first()).let { it != null && it == bound[before.first()] && it.id == target.parentId }
        val targetKey = if (request.operation is NavigationOperation.Pop) before[before.lastIndex - 1] else key(target)
        if (!active() || pending != null || !same(before, backStack) || resolve(source) != current ||
            resolve(targetKey) != target || !keepsParent() || !same(before, backStack) || !active() ||
            (request.operation is NavigationOperation.Pop && bound[targetKey] != target) ||
            (request.operation !is NavigationOperation.Pop && before.any { it === targetKey })
        ) {
            onOutcome(NavigationOutcome.Rejected(request.identity))
            return
        }
        val expected = when (request.operation) {
            is NavigationOperation.Push -> before + targetKey
            is NavigationOperation.Replace -> before.dropLast(1) + targetKey
            is NavigationOperation.ReplaceAboveRoot -> listOf(before.first(), targetKey)
            is NavigationOperation.Pop -> before.dropLast(1)
        }
        val admitted = Pending(request, expected, target)
        pending = admitted
        usedRequests.add(request.identity)
        applying = true
        try {
            visibleState.value = null
            if (!active() || pending !== admitted || !same(before, backStack) || resolve(source) != current) {
                if (pending === admitted) pending = null
                onOutcome(NavigationOutcome.Rejected(request.identity))
                return
            }
            admitted.accepted = true
            onOutcome(NavigationOutcome.Accepted(request.identity))
            var targetValid = true
            val validBeforeTarget =
                active() && pending === admitted && same(before, backStack) &&
                resolve(source) == current &&
                active() && pending === admitted && same(before, backStack) &&
                keepsParent() &&
                active() && pending === admitted && same(before, backStack)
            if (validBeforeTarget && request.operation !is NavigationOperation.Pop) {
                val stackObjects = mutableSetOf<Any>()
                Snapshot.observe(readObserver = { stackObjects += it }) { backStack.size }
                val structuralCursor = backStack.iterator()
                var stackMutated = false
                val globalWrite = Snapshot.registerGlobalWriteObserver { if (it in stackObjects) stackMutated = true }
                val applyWrite = Snapshot.registerApplyObserver { changed, _ ->
                    if (changed.any { it in stackObjects }) stackMutated = true
                }
                val resolvedTarget = try {
                    Snapshot.observe(writeObserver = { if (it in stackObjects) stackMutated = true }) {
                        resolve(targetKey)
                    }
                } finally {
                    globalWrite.dispose()
                    applyWrite.dispose()
                }
                if (!stackMutated && structuralCursor.hasNext()) {
                    try {
                        structuralCursor.next()
                    } catch (_: ConcurrentModificationException) {
                        stackMutated = true
                    }
                }
                targetValid = !stackMutated && resolvedTarget == target
            }
            val validAfterAccepted =
                validBeforeTarget && targetValid &&
                active() && pending === admitted && same(before, backStack)
            if (!validAfterAccepted) {
                applying = false
                if (pending === admitted) finish(NavigationOutcome.Cancelled(request.identity))
                return
            }
            when (request.operation) {
                is NavigationOperation.Push -> { bound[targetKey] = target; backStack.add(targetKey) }
                is NavigationOperation.Replace -> { bound[targetKey] = target; backStack[backStack.lastIndex] = targetKey }
                is NavigationOperation.ReplaceAboveRoot -> {
                    bound[targetKey] = target
                    // One change for whoever reads the stack at the same time.
                    Snapshot.withMutableSnapshot {
                        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                        backStack.add(targetKey)
                    }
                }
                is NavigationOperation.Pop -> backStack.removeAt(backStack.lastIndex)
            }
            usedEntries.add(target.id)
        } finally {
            applying = false
        }
        reconcile()
    }

    /** Correlation is cleared before callbacks; this host can never act on a successor's stack. */
    fun retire() {
        if (retired) return
        retired = true
        onRetired()
        visibleState.value = null
        val abandoned = pending
        pending = null
        collection?.cancel()
        collection = null
        owner.lifecycle.removeObserver(ownerObserver)
        rendered.values.forEach { it.owner.lifecycle.removeObserver(it.observer) }
        rendered.clear()
        bound.clear()
        if (owners[backStack] === this) owners.remove(backStack)
        if (abandoned?.accepted == true) onOutcome(NavigationOutcome.Cancelled(abandoned.request.identity))
    }

    /**
     * Supply these entries to rememberDecoratedNavEntries(entries = ..., entryDecorators = ...),
     * then NavDisplay(entries = ..., onBack = ...). Keep the caller's SaveableState/ViewModel
     * decorators. The backStack/entryProvider overload caches providers across host replacement
     * and must not be used to install a successor over the same retained stack.
     */
    fun entries(content: @Composable (K) -> Unit): List<NavEntry<K>> =
        backStack.map { entry(it, emptyMap(), content) }

    /** [metadata] gets the position of the page in the stack. */
    internal fun entries(metadata: (Int) -> Map<String, Any>, content: @Composable (K) -> Unit): List<NavEntry<K>> =
        backStack.mapIndexed { index, value -> entry(value, metadata(index), content) }

    private fun entry(value: K, metadata: Map<String, Any>, content: @Composable (K) -> Unit): NavEntry<K> {
        val description = requireNotNull(resolve(value)) { "Every key needs an opaque entry" }
        return NavEntry(value, contentKey = description.id.value, metadata = metadata) { actual ->
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(actual, lifecycleOwner, this) {
                val observer = LifecycleEventObserver { _, _ -> reconcile() }
                val binding = RenderedEntry(lifecycleOwner, observer)
                if (live()) {
                    rendered.put(actual, binding)?.let { it.owner.lifecycle.removeObserver(it.observer) }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    reconcile()
                }
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    if (rendered[actual] === binding) rendered.remove(actual)
                    reconcile()
                }
            }
            content(actual)
        }
    }

    private fun live() = !retired && owners[backStack] === this &&
        owner.lifecycle.currentState != Lifecycle.State.DESTROYED

    private fun active() = live() && owner.lifecycle.currentState == Lifecycle.State.RESUMED
    private fun resumed(value: K) = active() && rendered[value]?.owner?.lifecycle?.currentState == Lifecycle.State.RESUMED

    private fun reconcile() {
        if (applying || !live()) {
            publishVisibility()
            return
        }
        // Correlation metadata follows actual keys; it neither stores nor chooses history.
        bound.keys.toList().filter { known -> backStack.none { it === known } }.forEach(bound::remove)
        val admitted = pending
        if (admitted == null) {
            publishVisibility()
            return
        }
        if (!same(admitted.expected, backStack)) {
            finish(NavigationOutcome.Cancelled(admitted.request.identity))
        } else if (backStack.lastOrNull()?.let(::resumed) == true) {
            val actualKey = backStack.lastOrNull()
            val actual = actualKey?.let(resolve)
            if (pending !== admitted || !live()) return
            if (actual == admitted.target && bound[actualKey] == actual && same(admitted.expected, backStack)) {
                finish(NavigationOutcome.Committed(admitted.request.identity,
                    NavigationEntryAddress(identity, actual.id)))
            } else finish(NavigationOutcome.Cancelled(admitted.request.identity))
        }
        publishVisibility()
    }

    private fun publishVisibility() {
        visibleState.value = if (!applying && pending == null) visibleEntry else null
        if (visibleState.value != null) onPageShown()
    }

    private fun finish(outcome: NavigationOutcome) {
        pending = null
        publishVisibility()
        onOutcome(outcome)
    }

    private fun same(left: List<K>, right: List<K>) =
        left.size == right.size && left.indices.all { left[it] === right[it] }

    private class RenderedEntry(val owner: LifecycleOwner, val observer: LifecycleEventObserver)

    private class Pending<K>(val request: NavigationRequest, val expected: List<K>, val target: NavigationEntry) {
        var accepted = false
    }

    private companion object {
        // Identity keys: NavBackStack's list hash changes on every navigation operation.
        val owners = IdentityTable<NavBackStack<*>, ComposeNav3NavigationHost<*>>()
    }
}

/** Referential keys include a mutable NavBackStack, whose structural hash changes after every edit. */
private class IdentityTable<K : Any, V> {
    private val entries = mutableListOf<Pair<K, V>>()
    val keys: List<K> get() = entries.map { it.first }
    val values: List<V> get() = entries.map { it.second }
    operator fun get(key: K?): V? = entries.firstOrNull { it.first === key }?.second
    operator fun set(key: K, value: V) { put(key, value) }
    fun containsKey(key: K): Boolean = entries.any { it.first === key }
    fun put(key: K, value: V): V? {
        val previous = remove(key)
        entries.add(key to value)
        return previous
    }
    fun remove(key: K): V? {
        val index = entries.indexOfFirst { it.first === key }
        return if (index < 0) null else entries.removeAt(index).second
    }
    fun clear() = entries.clear()
}
