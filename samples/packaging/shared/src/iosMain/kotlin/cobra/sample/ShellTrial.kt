package cobra.sample

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cobra.navigation.NavigationActionId
import cobra.navigation.NavigationToolbarAction
import platform.Foundation.NSThread

/** 0xAARRGGBB for each appearance. */
data class ShellTrialColour(val light: Long, val dark: Long)

sealed interface ShellTrialBackground {
    data class Solid(val colour: ShellTrialColour) : ShellTrialBackground
    data class VerticalGradient(val top: ShellTrialColour, val bottom: ShellTrialColour) : ShellTrialBackground
}

/** [busyValue] is the spoken value while [state] is busy, which the library's action cannot carry yet. */
data class ShellTrialToolbarAction(
    val state: NavigationToolbarAction,
    val busyValue: String,
    val onInvoke: () -> Unit,
)

data class ShellTrialTab(
    val id: String,
    val label: String,
    val systemImage: String,
    val badge: Int = 0,
    val title: String,
    val action: ShellTrialToolbarAction? = null,
    val background: ShellTrialBackground,
)

data class ShellTrialDescription(val tabs: List<ShellTrialTab>, val selectedTab: String) {
    init {
        require(tabs.isNotEmpty() && tabs.map { it.id }.toSet().size == tabs.size) { "Tab IDs must be unique" }
        require(tabs.any { it.id == selectedTab }) { "The selected tab must be described" }
    }

    fun tab(id: String): ShellTrialTab? = tabs.firstOrNull { it.id == id }
}

/** Kotlin owns the description. Swift holds one [ShellTrialConnection] and draws what it reads from it. */
class ShellTrialShell(initial: ShellTrialDescription) {
    var description by mutableStateOf(initial)
        private set
    private var connection: ShellTrialConnection? = null

    fun update(change: (ShellTrialDescription) -> ShellTrialDescription) {
        requireMainThread()
        val next = change(description)
        if (next == description) return
        description = next
        connection?.changed()
    }

    /** The page's position in points. It is not part of the description: it changes on every frame of a scroll. */
    fun scrolled(tabId: String, offset: Double, range: Double) {
        requireMainThread()
        connection?.scrolled(tabId, offset, range)
    }

    /** A later connection closes the earlier one, so a replaced renderer cannot act. */
    fun connect(onChange: () -> Unit, onScroll: (String, Double, Double) -> Unit): ShellTrialConnection {
        requireMainThread()
        connection?.close()
        return ShellTrialConnection(this, onChange, onScroll).also { connection = it }
    }

    internal fun disconnect(closed: ShellTrialConnection) {
        if (connection === closed) connection = null
    }
}

/**
 * One renderer's access to the shell. A change is a signal without a value, so the renderer always reads the
 * latest description, and an action is resolved when it fires. [close] ends both directions for good.
 */
class ShellTrialConnection internal constructor(
    shell: ShellTrialShell,
    onChange: () -> Unit,
    onScroll: (String, Double, Double) -> Unit,
) {
    private var shell: ShellTrialShell? = shell
    private var onChange: (() -> Unit)? = onChange
    private var onScroll: ((String, Double, Double) -> Unit)? = onScroll

    val description: ShellTrialDescription? get() = shell?.description

    fun select(tabId: String) {
        shell?.update { if (it.tab(tabId) == null) it else it.copy(selectedTab = tabId) }
    }

    fun invoke(tabId: String, actionId: NavigationActionId) {
        requireMainThread()
        val action = shell?.description?.tab(tabId)?.action ?: return
        if (action.state.id == actionId && action.state.enabled && !action.state.busy) action.onInvoke()
    }

    fun close() {
        requireMainThread()
        shell?.disconnect(this)
        shell = null
        onChange = null
        onScroll = null
    }

    internal fun changed() {
        onChange?.invoke()
    }

    internal fun scrolled(tabId: String, offset: Double, range: Double) {
        onScroll?.invoke(tabId, offset, range)
    }
}

private fun requireMainThread() = check(NSThread.isMainThread) { "The shell belongs to the main thread" }
