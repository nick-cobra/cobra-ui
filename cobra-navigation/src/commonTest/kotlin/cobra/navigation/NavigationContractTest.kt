package cobra.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class NavigationContractTest {
    private val host = NavigationHostId(
        NavigationContextId("workspace"), NavigationMountId("mount-1"), NavigationTabKey("tasks"),
    )
    private val source = NavigationEntryAddress(host, NavigationEntryId("editor-1"))
    private val identity = NavigationRequestIdentity(source, NavigationOperationId("request-1"))
    private val parent = NavigationEntryId("list-1")
    private val target = NavigationEntry(NavigationEntryId("editor-2"), NavigationDestinationKey("editor"), parent)

    @Test
    fun repeatedDestinationsHaveIndependentEntriesAndRequests() {
        assertNotEquals(target, target.copy(id = source.entryId))
        assertEquals(target.destination, target.copy(id = source.entryId).destination)
        assertNotEquals(identity, identity.copy(operationId = NavigationOperationId("request-2")))
        assertNotEquals(host, host.copy(mountId = NavigationMountId("mount-2")))
    }

    @Test
    fun onlyAnExactCommittedRecipientCompletesEachOperation() {
        listOf(
            NavigationOperation.Push(target.copy(parentId = source.entryId)) to target.id,
            NavigationOperation.Pop(parent) to parent,
            NavigationOperation.Replace(target) to target.id,
        ).forEach { (operation, expectedId) ->
            val request = NavigationRequest(identity, operation)
            val recipient = NavigationEntryAddress(host, expectedId)
            assertEquals(recipient, request.committedEntry(NavigationOutcome.Committed(identity, recipient)))
            assertNull(request.committedEntry(NavigationOutcome.Committed(identity, source)))
            assertNull(request.committedEntry(NavigationOutcome.Accepted(identity)))
            assertNull(request.committedEntry(NavigationOutcome.Cancelled(identity)))
            assertNull(request.committedEntry(NavigationOutcome.Rejected(identity)))
        }
    }

    @Test
    fun lateOutcomeCannotAliasAnotherContextMountTabEntryOrRequest() {
        val request = NavigationRequest(identity, NavigationOperation.Pop(parent))
        val recipient = NavigationEntryAddress(host, parent)
        val others = listOf(
            identity.copy(source = source.copy(host = host.copy(contextId = NavigationContextId("other")))),
            identity.copy(source = source.copy(host = host.copy(mountId = NavigationMountId("mount-2")))),
            identity.copy(source = source.copy(host = host.copy(tab = NavigationTabKey("other")))),
            identity.copy(source = source.copy(entryId = NavigationEntryId("editor-2"))),
            identity.copy(operationId = NavigationOperationId("request-2")),
        )
        others.forEach { other ->
            assertNull(request.committedEntry(NavigationOutcome.Committed(other, recipient)))
        }
        assertNull(request.committedEntry(NavigationOutcome.Committed(
            identity, recipient.copy(host = host.copy(mountId = NavigationMountId("mount-2"))),
        )))
    }

    @Test
    fun toolbarAndExitAreCurrentEntryValuesWithoutProductActions() {
        val action = NavigationToolbarAction(NavigationActionId("save"), "Save", enabled = false, busy = true)
        val toolbar = NavigationToolbarState(source, "Editor", actions = listOf(action))
        assertEquals(source, toolbar.entry)
        assertEquals(listOf(action), toolbar.actions)
        assertEquals(null, toolbar.backAction)
        assertEquals(listOf(NavigationExitDisposition.AllowOuterPop, NavigationExitDisposition.Consumed),
            NavigationExitDisposition.entries)
    }
}
