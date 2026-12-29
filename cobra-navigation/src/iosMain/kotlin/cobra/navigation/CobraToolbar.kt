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
            val copy = actions.toList()
            val seen = HashSet<String>(copy.size)
            for (action in copy) {
                require(seen.add(bridgedId(action.id))) { "Duplicate toolbar action id: ${action.id}" }
            }
            return copy
        }

        /**
         * Swift `String` replaces unpaired UTF-16 surrogates with U+FFFD when bridging from Objective-C `NSString`.
         * Normalising unpaired surrogates here ensures two Kotlin action IDs can never collide after bridging.
         */
        fun bridgedId(id: String): String {
            var index = 0
            var changed = false
            val out = StringBuilder(id.length)
            while (index < id.length) {
                val ch = id[index]
                when {
                    ch.isHighSurrogate() && index + 1 < id.length && id[index + 1].isLowSurrogate() -> {
                        out.append(ch)
                        out.append(id[index + 1])
                        index += 2
                    }
                    ch.isSurrogate() -> {
                        out.append('\uFFFD')
                        changed = true
                        index += 1
                    }
                    else -> {
                        out.append(ch)
                        index += 1
                    }
                }
            }
            return if (changed) out.toString() else id
        }
    }
}
