package cobra.ui

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeAlertDialogTest {

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun enlargedThreeActionAlertUsesOneRowOrAWholeOrderedColumn() {
        val originalFontScale = RuntimeEnvironment.getFontScale()
        RuntimeEnvironment.setFontScale(1.5f)
        try {
            runComposeUiTest {
                val callbacks = mutableListOf<String>()
                setContent {
                    MaterialTheme {
                        NativeAlertDialog(
                            title = "Save changes?",
                            text = "This task has unsaved changes.",
                            modifier = Modifier.width(280.dp),
                            confirm = NativeDialogAction("Save") { callbacks += "save" },
                            additional = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive) { callbacks += "discard" },
                            dismiss = NativeDialogAction("Keep editing", NativeDialogActionStyle.Cancel) { callbacks += "keep" },
                            onDismissRequest = {},
                        )
                    }
                }
                val save = onNodeWithText("Save").fetchSemanticsNode().boundsInRoot
                val discard = onNodeWithText("Discard").fetchSemanticsNode().boundsInRoot
                val keep = onNodeWithText("Keep editing").fetchSemanticsNode().boundsInRoot
                val row = kotlin.math.abs(save.center.y - discard.center.y) < 1f &&
                    kotlin.math.abs(save.center.y - keep.center.y) < 1f
                val column = kotlin.math.abs(save.right - discard.right) < 1f &&
                    kotlin.math.abs(save.right - keep.right) < 1f && save.bottom <= discard.top && discard.bottom <= keep.top
                assertTrue(row || column, "Three actions must reflow together, not one above two: Save=$save Discard=$discard Keep=$keep")
                onNodeWithText("Save").performClick()
                onNodeWithText("Discard").performClick()
                onNodeWithText("Keep editing").performClick()
                assertEquals(listOf("save", "discard", "keep"), callbacks)
            }
        } finally {
            RuntimeEnvironment.setFontScale(originalFontScale)
        }
    }

    @Test
    fun threeActionAlertKeepsItsMessageRolesEnabledStateAndCallbacks() = runComposeUiTest {
        val callbacks = mutableListOf<String>()
        setContent {
            MaterialTheme {
                NativeAlertDialog(
                    title = "Replace payment?",
                    text = "The existing payment will be replaced.",
                    confirm = NativeDialogAction(
                        label = "Replace",
                        style = NativeDialogActionStyle.Destructive,
                        enabled = false,
                        onClick = { callbacks += "confirm" },
                    ),
                    additional = NativeDialogAction(
                        label = "Keep existing",
                        onClick = { callbacks += "additional" },
                    ),
                    dismiss = NativeDialogAction(
                        label = "Cancel",
                        style = NativeDialogActionStyle.Cancel,
                        onClick = { callbacks += "dismiss" },
                    ),
                    onDismissRequest = { callbacks += "request" },
                )
            }
        }

        onNodeWithText("Replace payment?").assertExists()
        onNodeWithText("The existing payment will be replaced.").assertExists()
        onNodeWithText("Replace").assertIsNotEnabled()
        onNodeWithText("Keep existing").assertIsEnabled().performClick()
        onNodeWithText("Cancel").assertIsEnabled().performClick()

        assertEquals(listOf("additional", "dismiss"), callbacks)
    }

    @Test
    fun defaultAlertSupportsAnOptionalDismissWithoutAMessage() = runComposeUiTest {
        val callbacks = mutableListOf<String>()
        setContent {
            MaterialTheme {
                NativeAlertDialog(
                    title = "Continue?",
                    text = null,
                    confirm = NativeDialogAction("Continue") { callbacks += "confirm" },
                    dismiss = NativeDialogAction(
                        label = "Not now",
                        style = NativeDialogActionStyle.Cancel,
                        onClick = { callbacks += "dismiss" },
                    ),
                    onDismissRequest = { callbacks += "request" },
                )
            }
        }

        onNodeWithText("Continue").assertIsEnabled().performClick()
        onNodeWithText("Not now").assertIsEnabled().performClick()

        assertEquals(listOf("confirm", "dismiss"), callbacks)
    }
}
