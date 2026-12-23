package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val TITLE = "Delete list?"
private const val SHORT = "This cannot be undone."
private val LONG = (1..20).joinToString(" ") { "Item $it is deleted for everyone who can see it." }

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeAlertMessageScrollTest {
    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun aLongMessageWithTwoActionsScrollsToItsEndInLandscape() = readToTheEnd("Delete", "Cancel")

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun aLongMessageWithThreeStackedActionsScrollsToItsEnd() = readToTheEnd("Delete", "Archive instead", "Cancel")

    private fun readToTheEnd(vararg actions: String) = atTwiceTheTextSize {
        runComposeUiTest {
            val pressed = mutableListOf<String>()
            show({ LONG }, actions.toList(), pressed)
            if (actions.size == 3) {
                val (confirm, additional, dismiss) = actions.map { bounds(it) }
                assertTrue(confirm.bottom <= additional.top && additional.bottom <= dismiss.top, "the actions are stacked")
            }

            val given = bounds(LONG).height
            val text = messageLayout()
            assertTrue(text.multiParagraph.height > given, "the message needs ${text.multiParagraph.height} and has $given")
            val message = onNodeWithText(LONG).fetchSemanticsNode()
            assertNotNull(message.config.getOrNull(SemanticsActions.ScrollBy), "a message of ${text.multiParagraph.height} in $given has no scroll action")
            assertEquals(0f, scrolled(), "a new alert starts at the top of its message")

            val fixed = (listOf(TITLE) + actions).associateWith { bounds(it) }
            do {
                val before = scrolled()
                onNodeWithText(LONG).performTouchInput { swipeUp() }
                waitForIdle()
            } while (scrolled() != before)

            val visible = bounds(LONG)
            val end = visible.top + messageLayout().let { it.getLineBottom(it.lineCount - 1) } - scrolled()
            assertEquals(LONG.length, messageLayout().let { it.getLineEnd(it.lineCount - 1) })
            assertTrue(scrolled() > 0f && end > visible.top && end <= visible.bottom, "the last line ends at $end in $visible")

            fixed.forEach { (label, place) ->
                onNodeWithText(label).assertIsDisplayed()
                assertEquals(place, bounds(label), label)
            }
            actions.forEach { onNodeWithText(it).performClick() }
            assertEquals(actions.toList(), pressed)
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun aNewMessageInTheSameAlertStartsAtItsTop() = atTwiceTheTextSize {
        runComposeUiTest {
            val next = LONG.replace("deleted", "archived")
            var message by mutableStateOf(LONG)
            show({ message }, listOf("Delete", "Cancel"), mutableListOf())
            onNodeWithText(LONG).performTouchInput { swipeUp() }
            waitForIdle()
            assertTrue(scrolled() > 0f, "the first message was scrolled")

            message = next
            waitForIdle()
            assertEquals(0f, scrolled(next))
            onNodeWithText(next).performTouchInput { swipeUp() }
            waitForIdle()
            assertTrue(scrolled(next) > 0f, "the new message scrolls too")
        }
    }

    // The known limit in the guide.

    @Test
    @Config(qualifiers = "w640dp-h240dp-land")
    fun aLongTitleInAVeryLowWindowCanLeaveLessThanOneLine() =
        assertLessThanOneLineIsLeft("Delete the list and every item that is still in it?", "Delete", "Cancel")

    @Test
    @Config(qualifiers = "w360dp-h320dp")
    fun threeStackedActionsInAVeryLowWindowCanLeaveLessThanOneLine() =
        assertLessThanOneLineIsLeft(TITLE, "Delete", "Archive instead", "Cancel")

    private fun assertLessThanOneLineIsLeft(title: String, vararg actions: String) = atTwiceTheTextSize {
        runComposeUiTest {
            show({ LONG }, actions.toList(), mutableListOf(), title)
            val line = messageLayout().let { it.getLineBottom(0) - it.getLineTop(0) }
            val given = bounds(LONG).height
            assertTrue(given < line, "a line needs $line and the message has $given")
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun aMessageThatFitsLooksAsBefore() = runComposeUiTest {
        show({ SHORT }, listOf("Delete", "Cancel"), mutableListOf())

        // Recorded before the message could scroll.
        val before = mapOf(
            TITLE to Rect(24f, 24f, 142f, 56f),
            SHORT to Rect(24f, 72f, 175f, 92f),
            "Cancel" to Rect(110f, 120f, 180f, 160f),
            "Delete" to Rect(188f, 120f, 256f, 160f),
        )
        assertEquals(before, listOf(TITLE, SHORT, "Cancel", "Delete").associateWith { bounds(it) })
        val range = onNodeWithText(SHORT).fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        assertEquals(0f, range?.maxValue?.invoke() ?: 0f)
    }

    private fun ComposeUiTest.show(message: () -> String, actions: List<String>, pressed: MutableList<String>, title: String = TITLE) {
        fun action(label: String) = NativeDialogAction(label) { pressed += label }
        setContent {
            MaterialTheme {
                NativeAlertDialog(
                    title = title,
                    text = message(),
                    confirm = action(actions.first()),
                    additional = actions.getOrNull(1)?.takeIf { actions.size == 3 }?.let(::action),
                    dismiss = action(actions.last()),
                    onDismissRequest = {},
                )
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.bounds(text: String) = onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.scrolled(message: String = LONG) =
        onNodeWithText(message).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun ComposeUiTest.messageLayout(): TextLayoutResult {
        val result = mutableListOf<TextLayoutResult>()
        onNodeWithText(LONG).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(result)
        return result.single()
    }

    private fun atTwiceTheTextSize(test: () -> Unit) {
        val original = RuntimeEnvironment.getFontScale()
        RuntimeEnvironment.setFontScale(2f)
        try {
            test()
        } finally {
            RuntimeEnvironment.setFontScale(original)
        }
    }
}
