package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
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
}
