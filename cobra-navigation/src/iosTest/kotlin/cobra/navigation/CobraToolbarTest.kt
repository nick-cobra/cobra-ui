package cobra.navigation

import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CobraToolbarTest {
    @Test
    fun actionRefusesBlankLabel() {
        assertFailsWith<IllegalArgumentException> {
            CobraToolbarAction(id = "save", label = "", onClick = {})
        }
        assertFailsWith<IllegalArgumentException> {
            CobraToolbarAction(id = "save", label = "   \t\n ", onClick = {})
        }
    }

    @Test
    fun toolbarRefusesRepeatedActionIdAtConstruction() {
        assertFailsWith<IllegalArgumentException> {
            CobraToolbar(
                title = "Edit",
                actions = listOf(
                    CobraToolbarAction(id = "save", label = "Save", onClick = {}),
                    CobraToolbarAction(id = "save", label = "Save copy", onClick = {}),
                ),
            )
        }
    }

    @Test
    fun toolbarRefusesRepeatedActionIdOnUpdateWithoutNotifyingOrMutating() {
        val initial = listOf(CobraToolbarAction(id = "save", label = "Save", onClick = {}))
        val toolbar = CobraToolbar(title = "Edit", actions = initial)
        var notifications = 0
        toolbar.observe { notifications++ }

        assertFailsWith<IllegalArgumentException> {
            toolbar.actions = listOf(
                CobraToolbarAction(id = "save", label = "Save", onClick = {}),
                CobraToolbarAction(id = "share", label = "Share", onClick = {}),
                CobraToolbarAction(id = "save", label = "Save again", onClick = {}),
            )
        }
        assertEquals(0, notifications)
        assertEquals(listOf("save"), toolbar.actions.map { it.id })
    }

    @Test
    fun actionRefusesUnpairedSurrogateIdsWhileKeepingValidUnicodeDistinct() {
        assertFailsWith<IllegalArgumentException> {
            CobraToolbarAction(id = "\uD800", label = "Lone high", onClick = {})
        }
        assertFailsWith<IllegalArgumentException> {
            CobraToolbarAction(id = "\uDC00", label = "Lone low", onClick = {})
        }
        // Valid surrogate pairs and canonically equivalent Unicode sequences remain valid and distinct.
        val toolbar = CobraToolbar(
            title = "Edit",
            actions = listOf(
                CobraToolbarAction(id = "\uD83D\uDCBE", label = "Save", onClick = {}),
                CobraToolbarAction(id = "\u00E9", label = "Composed", onClick = {}),
                CobraToolbarAction(id = "e\u0301", label = "Decomposed", onClick = {}),
            ),
        )
        assertEquals(3, toolbar.actions.size)
    }

    @Test
    fun toolbarNotifiesObserversUntilUnsubscribed() {
        val toolbar = CobraToolbar(title = "Recipe")
        var notifications = 0
        val stop = toolbar.observe { notifications++ }

        toolbar.title = "Recipe"
        assertEquals(0, notifications, "unchanged title should not notify")

        toolbar.title = "Apple cake"
        assertEquals(1, notifications)
        assertEquals("Apple cake", toolbar.title)

        toolbar.actions = listOf(CobraToolbarAction(id = "save", label = "Save", onClick = {}))
        assertEquals(2, notifications)
        assertEquals(listOf("save"), toolbar.actions.map { it.id })

        stop()
        stop()
        toolbar.title = "Changed after stop"
        toolbar.actions = emptyList()
        assertEquals(2, notifications, "stopped observer should receive no further updates")
    }

    @Test
    fun toolbarDefensivelyCopiesMutatedActionList() {
        val source = mutableListOf(CobraToolbarAction(id = "save", label = "Save", onClick = {}))
        val toolbar = CobraToolbar(title = "Edit", actions = source)
        source.add(CobraToolbarAction(id = "share", label = "Share", onClick = {}))
        assertEquals(listOf("save"), toolbar.actions.map { it.id })
    }

    @Test
    fun actionsGetterCannotBeCastToMutableListToBypassDuplicateValidation() {
        val toolbar = CobraToolbar(
            title = "Edit",
            actions = listOf(
                CobraToolbarAction(id = "share", label = "Share", onClick = {}),
                CobraToolbarAction(id = "save", label = "Save", onClick = {}),
            ),
        )
        val exposed = toolbar.actions
        @Suppress("UNCHECKED_CAST")
        val mutable = exposed as? MutableList<CobraToolbarAction>
        assertFalse(mutable != null, "actions getter must not expose a MutableList alias")
        assertEquals(listOf("share", "save"), toolbar.actions.map { it.id })
    }

    @Test
    fun cobraPageSupportsBothTitleAndToolbarConstructors() {
        val controllerA = UIViewController(nibName = null, bundle = null)
        var asked = 0
        val legacy = CobraPage(
            title = "Recipes",
            controller = controllerA,
            mayClose = { false },
            askToClose = { asked++ },
        )
        assertEquals("Recipes", legacy.title)
        assertEquals("Recipes", legacy.toolbar.title)
        assertEquals(emptyList(), legacy.toolbar.actions)
        assertSame(controllerA, legacy.controller)
        assertFalse(legacy.mayClose())
        legacy.askToClose()
        assertEquals(1, asked)

        val controllerB = UIViewController(nibName = null, bundle = null)
        val toolbar = CobraToolbar(
            title = "Apple cake",
            actions = listOf(CobraToolbarAction(id = "save", label = "Save", onClick = {})),
        )
        val withToolbar = CobraPage(toolbar = toolbar, controller = controllerB)
        assertSame(toolbar, withToolbar.toolbar)
        assertSame(controllerB, withToolbar.controller)
        assertEquals("Apple cake", withToolbar.title)
        toolbar.title = "Pear cake"
        assertEquals("Pear cake", withToolbar.title)
        assertTrue(withToolbar.mayClose())
    }
}
