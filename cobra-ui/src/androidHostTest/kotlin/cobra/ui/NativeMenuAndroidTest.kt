package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeMenuAndroidTest {
    @Test
    fun overflowUsesCallerSlotsCurrentCallbacksAndMaterialItemRoles() = runComposeUiTest {
        val received = mutableListOf<String>()
        var current by mutableStateOf(false)
        setContent {
            MaterialTheme {
                val callbackVersion = if (current) "current" else "old"
                NativeOverflowMenu(
                    icon = { Text("Actions") },
                    contentDescription = "Task actions",
                    selectedIndicator = { Text("Current") },
                    items = listOf(
                        NativeMenuItem("Title", { received.add(callbackVersion) }, id = "title", selected = true, testTag = "title", secondaryLabel = "Alphabetical"),
                        NativeMenuItem("Rename", {}, id = "rename", enabled = false),
                        NativeMenuItem("Remove", { received.add("remove") }, id = "remove", destructive = true, dividerBefore = true),
                    ),
                )
            }
        }
        onNodeWithText("Actions").performClick()
        onNodeWithText("Alphabetical", useUnmergedTree = true).assertExists()
        onNodeWithTag("title-check", useUnmergedTree = true).assertExists()
        onNodeWithText("Rename").assertIsNotEnabled()
        current = true
        waitForIdle()
        onNodeWithText("Title").performClick()
        assertEquals(listOf("current"), received)
        onNodeWithText("Actions").performClick()
        onNodeWithText("Remove").performClick()
        assertEquals(listOf("current", "remove"), received)
    }

    @Test
    fun emptyOverflowDoesNotExposeATrigger() = runComposeUiTest {
        setContent {
            MaterialTheme {
                NativeOverflowMenu(
                    icon = { Text("Actions") },
                    contentDescription = "Task actions",
                    items = emptyList(),
                    selectedIndicator = { Text("Current") },
                )
            }
        }
        onNodeWithText("Actions").assertDoesNotExist()
        onNodeWithContentDescription("Task actions").assertDoesNotExist()
    }

    @Test
    fun anchorDropdownOpensBelowTheTriggerBounds() = runComposeUiTest {
        setContent {
            MaterialTheme {
                NativeMenuAnchor(
                    contentDescription = "Menu",
                    expanded = true,
                    selectedIndicator = { Text("*") },
                    items = listOf(NativeMenuItem("Item 1", {}, testTag = "item-1")),
                ) {
                    Box(Modifier.size(width = 120.dp, height = 56.dp).testTag("trigger"))
                }
            }
        }
        waitForIdle()
        val triggerNode = onNodeWithTag("trigger").fetchSemanticsNode()
        val triggerBottom = triggerNode.positionOnScreen.y + triggerNode.size.height
        val itemTop = onNodeWithTag("item-1").fetchSemanticsNode().positionOnScreen.y
        assertTrue(itemTop >= triggerBottom - 1f, "dropdown top ($itemTop) should clear trigger bottom ($triggerBottom)")
    }

    @Test
    fun anEmptyListShowsTheContentWithoutAMenu() = runComposeUiTest {
        setContent {
            MaterialTheme {
                NativeMenuAnchor("Menu", emptyList(), { Text("*") }, Modifier.testTag("anchor"), expanded = true) {
                    Text("Status: Open")
                }
            }
        }
        onNodeWithText("Status: Open").assertIsDisplayed()
        onNodeWithTag("anchor").assertIsDisplayed()
        onAllNodes(isPopup()).assertCountEquals(0)
    }

    @Test
    fun theContentKeepsItsStateWhileTheListIsEmpty() = runComposeUiTest {
        val open = listOf(NativeMenuItem("Item 1", {}))
        var items by mutableStateOf(open)
        var created = 0
        val events = mutableListOf<Boolean>()
        setContent {
            MaterialTheme {
                NativeMenuAnchor("Menu", items, { Text("*") }, expanded = true, onExpandedChange = { events += it }) {
                    remember { ++created }
                    Text("Status: Open")
                }
            }
        }
        onNodeWithText("Item 1").assertIsDisplayed()
        onAllNodes(isPopup()).assertCountEquals(1)
        items = emptyList()
        waitForIdle()
        onNodeWithText("Item 1").assertDoesNotExist()
        onAllNodes(isPopup()).assertCountEquals(0)
        items = open
        waitForIdle()
        assertEquals(1, created, "times the content's state was created")
        onNodeWithText("Item 1").assertIsDisplayed()
        assertEquals(emptyList(), events)
    }

    @Test
    fun onlyEnabledItemsReplaceMaterialsTextColour() = runComposeUiTest {
        var error = Color.Unspecified
        var secondary = Color.Unspecified
        var ordinary = Color.Unspecified
        var disabled = Color.Unspecified
        setContent {
            MaterialTheme {
                error = MaterialTheme.colorScheme.error
                secondary = MaterialTheme.colorScheme.onSurfaceVariant
                ordinary = MenuDefaults.itemColors().textColor
                disabled = MenuDefaults.itemColors().disabledTextColor
                NativeMenuAnchor(
                    contentDescription = "Menu",
                    expanded = true,
                    selectedIndicator = { Text("*") },
                    items = listOf(
                        NativeMenuItem("Delete", {}, destructive = true, secondaryLabel = "Second line of Delete"),
                        NativeMenuItem("Open", {}, secondaryLabel = "Second line of Open"),
                        NativeMenuItem("Rename", {}, enabled = false, secondaryLabel = "Second line of Rename"),
                        NativeMenuItem("Remove", {}, destructive = true, enabled = false, secondaryLabel = "Second line of Remove"),
                    ),
                ) {}
            }
        }
        val enabled = mapOf("Delete" to error, "Second line of Delete" to secondary, "Open" to ordinary, "Second line of Open" to secondary)
        assertEquals(enabled, enabled.mapValues { textColour(it.key) }, "enabled")
        val texts = listOf("Rename", "Second line of Rename", "Remove", "Second line of Remove")
        assertEquals(texts.associateWith { disabled }, texts.associateWith { textColour(it) }, "disabled")
    }

    private fun ComposeUiTest.textColour(text: String): Color {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        return layouts.single().layoutInput.style.color
    }
}
