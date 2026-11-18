package cobra.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertController
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalForeignApi::class, ExperimentalTestApi::class)
class NativeAlertPresentationTest {
    @Test
    fun confirmUsesTheCurrentCompositionCallback() = assertCurrentAction("Continue")

    @Test
    fun destructiveUsesTheCurrentCompositionCallback() = assertCurrentAction("Delete draft")

    @Test
    fun cancelUsesTheCurrentCompositionCallback() = assertCurrentAction("Cancel")

    private fun assertCurrentAction(label: String) = runComposeUiTest {
        val fixture = AlertFixture()
        var revision by mutableStateOf(1)
        val received = mutableListOf<String>()
        setContent {
            val current = revision
            NativeAlertPresentation(
                title = "Choose an action",
                text = "Synthetic draft",
                confirm = NativeDialogAction("Continue") { received += "Continue:$current" },
                additional = NativeDialogAction("Delete draft", NativeDialogActionStyle.Destructive) {
                    received += "Delete draft:$current"
                },
                dismiss = NativeDialogAction("Cancel", NativeDialogActionStyle.Cancel) { received += "Cancel:$current" },
                onDismissRequest = { received += "request:$current" },
                presenter = fixture.presenter,
            )
        }
        waitForIdle()
        val original = fixture.controllers.single()
        revision = 2
        waitForIdle()
        assertSame(original, fixture.controllers.single(), "Callback changes must retain the system alert")
        fixture.actions.single().getValue(label).invoke(null)
        fixture.actions.single().getValue(label).invoke(null)
        assertEquals(listOf("$label:2"), received, "The retained controller must dispatch the current action once")
    }

    @Test
    fun leavingTheCompositionInvalidatesItsOldActions() = runComposeUiTest {
        val fixture = AlertFixture()
        var visible by mutableStateOf(true)
        var received = 0
        setContent {
            if (visible) {
                NativeAlertPresentation("Continue?", null, NativeDialogAction("Continue") { received++ },
                    null, null, {}, fixture.presenter)
            }
        }
        waitForIdle()
        val oldAction = fixture.actions.single().getValue("Continue")
        visible = false
        waitForIdle()
        oldAction(null)
        assertEquals(0, received, "A disposed composition must not dispatch its former action")
    }

    @Test
    fun replacingTheVisualSpecInvalidatesOnlyTheOldController() = runComposeUiTest {
        val fixture = AlertFixture()
        var title by mutableStateOf("First draft")
        val received = mutableListOf<String>()
        setContent {
            val current = title
            NativeAlertPresentation(current, null, NativeDialogAction("Continue") { received += current },
                null, null, {}, fixture.presenter)
        }
        waitForIdle()
        title = "Second draft"
        waitForIdle()
        assertEquals(listOf("First draft", "Second draft"), fixture.controllers.map { it.title })
        fixture.actions.first().getValue("Continue")(null)
        assertEquals(emptyList(), received)
        fixture.actions.last().getValue("Continue")(null)
        assertEquals(listOf("Second draft"), received)
    }

    private class AlertFixture {
        val controllers = mutableListOf<UIAlertController>()
        val actions = mutableListOf<Map<String, (UIAlertAction?) -> Unit>>()
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                UIViewController(nibName = null, bundle = null),
                presentedController = { null }, isDismissing = { false }, isAttachedToWindow = { true },
            ),
            controllerFactory = { spec, confirm, additional, dismiss ->
                val handlers = mutableMapOf<String, (UIAlertAction?) -> Unit>()
                makeNativeAlertController(spec, confirm, dismiss, additional) { title, style, handler ->
                    UIAlertAction.actionWithTitle(title, style, handler).also { handlers[title] = handler }
                }.also { controllers += it; actions += handlers }
            },
            presentController = { _, _, completion -> completion() },
            dismissController = { _, completion -> completion() },
        )
    }
}
