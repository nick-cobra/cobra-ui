package cobra.navigation

/**
 * One trailing button in a native iOS navigation bar described by [CobraToolbar].
 *
 * @param id stable caller identifier; keeping an [id] across updates keeps the mounted bar button.
 * @param label non-blank button label, also used as the VoiceOver accessibility label and symbol fallback.
 * @param systemImage optional SF Symbol name; known symbols render the symbol, unknown or absent values render [label].
 * @param enabled whether tapping this action is permitted.
 * @param busy when `true`, shows a native spinner instead of the button and ignores taps.
 * @param busyLabel optional accessibility value spoken while [busy] is `true`.
 * @param onClick invoked once on tap while [enabled] is `true` and [busy] is `false`.
 */
public class CobraToolbarAction(
    public val id: String,
    public val label: String,
    public val systemImage: String? = null,
    public val enabled: Boolean = true,
    public val busy: Boolean = false,
    public val busyLabel: String? = null,
    public val onClick: () -> Unit,
) {
    init {
        require(label.isNotBlank()) { "Toolbar action label must not be blank" }
        require(hasNoUnpairedSurrogates(id)) { "Toolbar action id must contain valid Unicode scalar values" }
    }
}

/**
 * Mutable navigation bar title and trailing actions for an iOS [CobraPage].
 *
 * Mutate [title] and [actions] on the main thread; the mounted Swift navigation bar updates in place
 * without replacing the page's content controller.
 */
public class CobraToolbar(
    title: String,
    actions: List<CobraToolbarAction> = emptyList(),
) {
    private class Observer(val onChange: () -> Unit)

    private var currentTitle: String = title
    private var currentActions: List<CobraToolbarAction> = validateActions(actions)
    private var observers: List<Observer> = emptyList()

    public var title: String
        get() = currentTitle
        set(value) {
            if (currentTitle == value) return
            currentTitle = value
            notifyObservers()
        }

    public var actions: List<CobraToolbarAction>
        get() = currentActions
        set(value) {
            val validated = validateActions(value)
            currentActions = validated
            notifyObservers()
        }

    /**
     * Subscribes [onChange] to subsequent [title] and [actions] updates.
     *
     * @return an idempotent closure that removes this subscription.
     */
    public fun observe(onChange: () -> Unit): () -> Unit {
        val observer = Observer(onChange)
        observers = observers + observer
        var active = true
        return {
            if (active) {
                active = false
                observers = observers.filterNot { it === observer }
            }
        }
    }

    private fun notifyObservers() {
        val snapshot = observers
        for (observer in snapshot) {
            observer.onChange()
        }
    }

    private companion object {
        fun validateActions(actions: List<CobraToolbarAction>): List<CobraToolbarAction> {
            val copy = ArrayList<CobraToolbarAction>(actions.size)
            val seen = HashSet<String>(actions.size)
            for (action in actions) {
                require(seen.add(action.id)) { "Duplicate toolbar action id: ${action.id}" }
                copy.add(action)
            }
            return ReadOnlyActionList(copy)
        }
    }
}

private class ReadOnlyActionList(
    private val backing: List<CobraToolbarAction>,
) : AbstractList<CobraToolbarAction>() {
    override val size: Int
        get() = backing.size

    override fun get(index: Int): CobraToolbarAction = backing[index]
}

private fun hasNoUnpairedSurrogates(value: String): Boolean {
    var index = 0
    while (index < value.length) {
        val ch = value[index]
        if (ch.isHighSurrogate()) {
            if (index + 1 >= value.length || !value[index + 1].isLowSurrogate()) return false
            index += 2
        } else if (ch.isLowSurrogate()) {
            return false
        } else {
            index += 1
        }
    }
    return true
}
