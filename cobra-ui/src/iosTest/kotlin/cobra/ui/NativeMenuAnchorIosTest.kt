package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIControlEventTouchCancel
import platform.UIKit.UIControlEventTouchDown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The menus in a window, with the frames of a real composition. */
@OptIn(ExperimentalForeignApi::class)
class NativeMenuAnchorIosTest {
    private val open = listOf(NativeMenuItem("Open", {}))

    @Test
    fun anEmptyListShowsTheContentWithoutAMenu() {
        var size = IntSize.Zero
        var anchor = IntSize.Zero
        buttonWindow({
            NativeMenuAnchor("Actions", emptyList(), {}, Modifier.onSizeChanged { anchor = it }.padding(10.dp)) {
                Box(Modifier.size(120.dp, 48.dp).onSizeChanged { size = it })
            }
        }) {
            assertTrue(size.width > 0 && size.height > 0, "the content has the size $size")
            assertTrue(anchor.width > size.width && anchor.height > size.height, "the anchor has the size $anchor")
            assertEquals(emptyList(), buttons)
        }
    }

    @Test
    fun theContentKeepsItsStateWhileTheListIsEmpty() {
        var items by mutableStateOf(open)
        var created = 0
        buttonWindow({
            NativeMenuAnchor("Actions", items, {}) {
                remember { ++created }
                Box(Modifier.size(120.dp, 48.dp))
            }
        }) {
            assertEquals(listOf("Open"), buttons.single().menuActions.map { it.title })
            items = emptyList()
            settle()
            assertEquals(emptyList(), buttons)
            items = open
            settle()
            assertEquals(1, created, "times the content's state was created")
            assertEquals(listOf("Open"), buttons.single().menuActions.map { it.title })
        }
    }

    @Test
    fun aListThatBecomesEmptyUnderAnOpenMenuReportsOneDismissal() {
        var items by mutableStateOf(open)
        val events = mutableListOf<Boolean>()
        buttonWindow({
            NativeMenuAnchor("Actions", items, {}, onExpandedChange = { events += it }) {
                Box(Modifier.size(120.dp, 48.dp))
            }
        }) {
            val oldButton = buttons.single()
            val oldAction = oldButton.menuActions.single()
            oldButton.sendActionsForControlEvents(UIControlEventTouchDown)
            assertEquals(listOf(true), events)
            items = emptyList()
            settle()
            assertEquals(emptyList(), buttons)
            assertEquals(listOf(true, false), events)
            items = open
            settle()
            oldButton.sendActionsForControlEvents(UIControlEventTouchCancel)
            oldButton.sendAction(oldAction)
            assertEquals(listOf(true, false), events, "after the items are back and the old button reports again")
        }
    }

    @Test
    fun anEmptyOverflowMenuShowsNothing() {
        var icons = 0
        buttonWindow({
            NativeOverflowMenu({ SideEffect { icons++ } }, "Actions", emptyList(), {})
        }) {
            assertEquals(0, icons, "times the icon was composed")
            assertEquals(emptyList(), buttons)
        }
    }

    @Test
    fun anActionOfTheOldMenuRunsNothingOnceTheCompositionShowsAnotherRow() {
        var selected by mutableStateOf("A")
        val deleted = mutableListOf<String>()
        var sendOldAction: (() -> Unit)? = null
        buttonWindow({
            val row = selected
            NativeMenuAnchor(
                contentDescription = "Actions",
                items = listOf(NativeMenuItem("Delete", { deleted += row }, id = "delete")),
                selectedIndicator = {},
                menuKey = row,
            ) {
                Box(Modifier.size(120.dp, 48.dp))
            }
            SideEffect {
                if (row == "B") {
                    sendOldAction?.invoke()
                    sendOldAction = null
                }
            }
        }) {
            val button = buttons.single()
            val oldMenu = button.menu
            val oldAction = button.menuActions.single()
            var oldMenuWasThere: Boolean? = null
            sendOldAction = {
                oldMenuWasThere = button.menu == oldMenu
                button.sendAction(oldAction)
            }
            selected = "B"
            settle()
            assertEquals(true, oldMenuWasThere, "the action was sent before the host's update")
            assertEquals(emptyList(), deleted, "deleted by the old menu")
            button.sendAction(button.menuActions.single())
            assertEquals(listOf("B"), deleted)
        }
    }

    private val UIButton.menuActions: List<UIAction> get() = menu!!.children.map { it as UIAction }
}
