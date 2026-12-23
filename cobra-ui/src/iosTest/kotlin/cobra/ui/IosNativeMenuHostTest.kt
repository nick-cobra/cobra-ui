package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAction
import platform.UIKit.UIMenu
import platform.UIKit.UIMenuElementAttributesDestructive
import platform.UIKit.UIMenuElementAttributesDisabled
import platform.UIKit.UIMenuElementState
import platform.UIKit.accessibilityLabel
import platform.UIKit.isAccessibilityElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosNativeMenuHostTest {
    @Test
    fun retainedUIKitActionInvokesCurrentCallbackWithoutRebuildingTheMenu() {
        val received = mutableListOf<String>()
        var items = listOf(NativeMenuItem("Title", { received.add("old") }, id = "sort-title"))
        val host = host { items }
        val menu = host.button.menu!!
        val retained = menu.children.single() as UIAction
        items = listOf(NativeMenuItem("Title", { received.add("current") }, id = "sort-title"))
        host.update("Sort examples")

        assertEquals(menu, host.button.menu)
        host.button.sendAction(retained)
        assertEquals(listOf("current"), received)
        host.dispose()
    }

    @Test
    fun nativeRolesSectionsAndSubtitleUseTheCurrentItemMetadata() {
        val host = host {
            listOf(
                NativeMenuItem("Manual", {}, id = "manual", selected = true, secondaryLabel = "Current order"),
                NativeMenuItem("Remove", {}, id = "remove", dividerBefore = true, destructive = true, enabled = false),
            )
        }
        val groups = host.button.menu!!.children.map { it as UIMenu }
        assertEquals(2, groups.size)
        val selected = groups[0].children.single() as UIAction
        val disabled = groups[1].children.single() as UIAction
        assertEquals("Manual", selected.title)
        assertEquals("Current order", selected.subtitle)
        assertEquals(UIMenuElementState.UIMenuElementStateOn, selected.state)
        assertEquals(UIMenuElementAttributesDestructive or UIMenuElementAttributesDisabled, disabled.attributes)
        host.dispose()
    }

    @Test
    fun oldUIKitActionsCannotDispatchAfterReorderRemovalOrRoleChange() {
        val received = mutableListOf<String>()
        val first = NativeMenuItem("First", { received.add("first") }, id = "first")
        val second = NativeMenuItem("Second", { received.add("second") }, id = "second")
        var items = listOf(first, second)
        val host = host { items }
        val original = host.button.menu!!.children[0] as UIAction
        items = listOf(second, first)
        host.update("Actions")
        host.button.sendAction(original)
        assertTrue(received.isEmpty())
        val reordered = host.button.menu!!.children[1] as UIAction
        host.button.sendAction(reordered)
        assertEquals(listOf("first"), received)

        items = listOf(second)
        host.update("Actions")
        host.button.sendAction(reordered)
        assertEquals(listOf("first"), received)
        val enabled = host.button.menu!!.children.single() as UIAction
        items = listOf(second.copy(enabled = false, selected = true, destructive = true))
        host.update("Actions")
        host.button.sendAction(enabled)
        host.button.sendAction(host.button.menu!!.children.single() as UIAction)
        assertEquals(listOf("first"), received)
        host.dispose()
    }

    @Test
    fun changedMenuKeyRetiresActionsButExternalExpansionDoesNotPresent() {
        var calls = 0
        var key = "first"
        val events = mutableListOf<Boolean>()
        val host = IosNativeOverflowMenuHost(
            nativeAccessibilityEnabled = false,
            itemProvider = { listOf(NativeMenuItem("Open", { calls++ })) },
            menuKeyProvider = { key },
            expandedProvider = { true },
            onExpandedChange = events::add,
        )
        val originalMenu = host.button.menu!!
        val originalAction = originalMenu.children.single() as UIAction
        key = "second"
        host.update("Actions")
        assertNotEquals(originalMenu, host.button.menu)
        host.button.sendAction(originalAction)
        assertEquals(0, calls)
        assertTrue(events.isEmpty())
        host.dispose()
        assertNull(host.button.menu)
    }

    @Test
    fun nativeAccessibilityIsOptInAndLabelsTheSinglePrimaryMenuButton() {
        val native = IosNativeOverflowMenuHost(true, { listOf(NativeMenuItem("Open", {})) }, { "" }, { null }, {})
        native.update("Task actions")
        assertTrue(native.button.showsMenuAsPrimaryAction)
        assertTrue(native.button.isAccessibilityElement)
        assertEquals("Task actions", native.button.accessibilityLabel)
        val shared = host { listOf(NativeMenuItem("Open", {})) }
        assertFalse(shared.button.isAccessibilityElement)
        native.dispose()
        shared.dispose()
    }

    @Test
    fun retainedActionCannotDispatchAfterItsCompositionHostIsDisposed() {
        var calls = 0
        val host = host { listOf(NativeMenuItem("Open", { calls++ })) }
        val retained = host.button.menu!!.children.single() as UIAction
        host.dispose()
        host.button.sendAction(retained)
        assertEquals(0, calls)
    }

    @Test
    fun disposeRemovesBothTouchActionsToBreakTheRetainCycle() {
        val events = mutableListOf<Boolean>()
        val host = IosNativeOverflowMenuHost(
            nativeAccessibilityEnabled = false,
            itemProvider = { listOf(NativeMenuItem("Open", {})) },
            menuKeyProvider = { "" },
            expandedProvider = { null },
            onExpandedChange = events::add,
        )
        host.dispose()
        host.button.sendActionsForControlEvents(platform.UIKit.UIControlEventTouchDown)
        host.button.sendActionsForControlEvents(platform.UIKit.UIControlEventTouchCancel)
        assertTrue(events.isEmpty(), "disposed button must no longer retain or invoke host touch actions")
    }

    @Test
    fun itemsWithTheSameLabelRunTheirOwnCallbacks() {
        val received = mutableListOf<String>()
        val host = host {
            listOf(NativeMenuItem("Sam Lee", { received += "first" }), NativeMenuItem("Sam Lee", { received += "second" }))
        }
        val (first, second) = host.actions
        host.button.sendAction(first)
        assertEquals(listOf("first"), received)
        host.button.sendAction(second)
        assertEquals(listOf("first", "second"), received)
        host.dispose()
    }

    @Test
    fun aDisabledItemDoesNotGiveItsActionToTheNextItemWithTheSameLabel() {
        val received = mutableListOf<String>()
        val host = host {
            listOf(
                NativeMenuItem("Sam Lee", { received += "first" }, enabled = false),
                NativeMenuItem("Sam Lee", { received += "second" }),
            )
        }
        val (first, second) = host.actions
        host.button.sendAction(second)
        assertEquals(listOf("second"), received)
        host.button.sendAction(first)
        assertEquals(listOf("second"), received)
        host.dispose()
    }

    @Test
    fun aChangedMenuKeyRejectsTheOldActionBeforeTheUpdate() {
        var key = "A"
        rejectsTheOldActionBeforeTheUpdate(key = { key }, label = { "Delete" }) { key = "B" }
    }

    @Test
    fun aChangedLabelRejectsTheOldActionBeforeTheUpdate() {
        var label = "Delete A"
        rejectsTheOldActionBeforeTheUpdate(key = { "" }, label = { label }) { label = "Delete B" }
    }

    @Test
    fun anyOtherVisibleChangeRejectsTheOldActionBeforeTheUpdate() {
        val received = mutableListOf<String>()
        val close = NativeMenuItem("Close", { received += "close" }, id = "close")
        val delete = NativeMenuItem("Delete", { received += "delete" }, id = "delete")
        val changes = mapOf(
            "order" to listOf(delete, close),
            "added item" to listOf(close, delete, NativeMenuItem("New", {})),
            "removed item" to listOf(delete),
            "second line" to listOf(close, delete.copy(secondaryLabel = "Now")),
            "selected" to listOf(close, delete.copy(selected = true)),
            "destructive" to listOf(close, delete.copy(destructive = true)),
            "disabled" to listOf(close, delete.copy(enabled = false)),
            "divider" to listOf(close, delete.copy(dividerBefore = true)),
            "ID" to listOf(close.copy(id = "other"), delete),
        )
        val ran = changes.filterValues { changed ->
            var items = listOf(close, delete)
            val host = host { items }
            val old = host.actions.last()
            received.clear()
            items = changed
            host.button.sendAction(old)
            host.dispose()
            received.isNotEmpty()
        }
        assertEquals(emptySet(), ran.keys, "changes after which the old Delete still ran")
    }

    private fun rejectsTheOldActionBeforeTheUpdate(key: () -> String, label: () -> String, change: () -> Unit) {
        var calls = 0
        val events = mutableListOf<Boolean>()
        val host = IosNativeOverflowMenuHost(
            nativeAccessibilityEnabled = false,
            itemProvider = { listOf(NativeMenuItem(label(), { calls++ }, id = "delete")) },
            menuKeyProvider = key,
            expandedProvider = { null },
            onExpandedChange = events::add,
        )
        val old = host.actions.single()
        host.button.sendActionsForControlEvents(platform.UIKit.UIControlEventTouchDown)
        change()
        host.button.sendAction(old)
        assertEquals(0, calls)
        assertEquals(listOf(true), events)
        host.update("Actions")
        assertEquals(listOf(true, false), events)
        host.button.sendAction(host.actions.single())
        assertEquals(1, calls)
        host.dispose()
    }

    @Test
    fun aChangedCallbackAloneRunsBeforeTheUpdate() {
        val received = mutableListOf<String>()
        var version = "old"
        val host = host {
            val current = version
            listOf(NativeMenuItem("Delete", { received += current }))
        }
        val kept = host.actions.single()
        version = "current"
        host.button.sendAction(kept)
        assertEquals(listOf("current"), received)
        host.dispose()
    }

    private val IosNativeOverflowMenuHost.actions: List<UIAction> get() = button.menu!!.children.map { it as UIAction }

    private fun host(items: () -> List<NativeMenuItem>) =
        IosNativeOverflowMenuHost(false, items, { "" }, { null }, {})
}
