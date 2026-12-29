package cobra.navigation

data class NavigationDestinationKey(val value: String)
data class NavigationTabKey(val value: String)
data class NavigationContextId(val value: String)
data class NavigationMountId(val value: String)
data class NavigationOperationId(val value: String)
data class NavigationActionId(val value: String)

/** Opaque caller-issued lifetimes, not permission or account credentials. */
data class NavigationHostId(
    val contextId: NavigationContextId,
    val mountId: NavigationMountId,
    val tab: NavigationTabKey? = null,
)

data class NavigationEntryAddress(val host: NavigationHostId, val entryId: NavigationEntryId)

data class NavigationRequestIdentity(
    val source: NavigationEntryAddress,
    val operationId: NavigationOperationId,
)

/** An entry description; the platform host owns the actual stack. */
data class NavigationEntry(
    val id: NavigationEntryId,
    val destination: NavigationDestinationKey,
    val parentId: NavigationEntryId?,
)

sealed interface NavigationOperation {
    data class Push(val entry: NavigationEntry) : NavigationOperation
    data class Pop(val parentId: NavigationEntryId) : NavigationOperation
    data class Replace(val entry: NavigationEntry) : NavigationOperation

    /** Closes every page above the root and opens [entry], which names the root as its parent. */
    data class ReplaceAboveRoot(val entry: NavigationEntry) : NavigationOperation
}

data class NavigationRequest(val identity: NavigationRequestIdentity, val operation: NavigationOperation) {
    /** Correlation only. The host must separately validate current ownership and authorisation. */
    fun committedEntry(outcome: NavigationOutcome): NavigationEntryAddress? {
        if (outcome !is NavigationOutcome.Committed || outcome.request != identity) return null
        val expectedId = when (val operation = operation) {
            is NavigationOperation.Push -> operation.entry.id
            is NavigationOperation.Pop -> operation.parentId
            is NavigationOperation.Replace -> operation.entry.id
            is NavigationOperation.ReplaceAboveRoot -> operation.entry.id
        }
        val expected = NavigationEntryAddress(identity.source.host, expectedId)
        return outcome.visibleEntry.takeIf { it == expected }
    }
}

sealed interface NavigationOutcome {
    val request: NavigationRequestIdentity

    /** Admission does not report a completed native transition. */
    data class Accepted(override val request: NavigationRequestIdentity) : NavigationOutcome
    data class Committed(
        override val request: NavigationRequestIdentity,
        val visibleEntry: NavigationEntryAddress,
    ) : NavigationOutcome
    data class Cancelled(override val request: NavigationRequestIdentity) : NavigationOutcome
    data class Rejected(override val request: NavigationRequestIdentity) : NavigationOutcome
}

data class NavigationToolbarAction(
    val id: NavigationActionId,
    val label: String,
    val enabled: Boolean = true,
    val busy: Boolean = false,
)

data class NavigationToolbarState(
    val entry: NavigationEntryAddress,
    val title: String,
    val backAction: NavigationToolbarAction? = null,
    val actions: List<NavigationToolbarAction> = emptyList(),
)

enum class NavigationExitDisposition { AllowOuterPop, Consumed }
