package cobra.sample

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.NativeDismissResult
import cobra.ui.NativeSheet
import cobra.ui.NativeStepSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import platform.UIKit.UIViewController

/** Alerts and sheets that stay up for as long as [open] names them, so a test decides what closes and when. */
public class StackedDismissalProbe {
    public var open: Set<String> by mutableStateOf(emptySet())
    public var lowerTitle: String by mutableStateOf("Lower")
    private val calls = mutableStateListOf<String>()

    /** Every callback the library has run, in order. */
    public val received: List<String> get() = calls.toList()

    /** A screen that owns [names]: "Sheet" and "Steps" are sheets with the alert "Inside", any other is an alert. */
    public fun createScreen(names: List<String>): UIViewController = createCobraUIContentController {
        MaterialTheme {
            Text("Received: ${calls.joinToString()}", Modifier.safeDrawingPadding())
            names.forEach { Presentation(it) }
        }
    }

    @Composable
    private fun Presentation(name: String) = when (name) {
        "Sheet" -> if (name in open) {
            NativeSheet({ calls += "request $name" }, rememberNativePresentationEnvironment { it() }) { Alert("Inside") }
        } else Unit
        "Steps" -> NativeStepSheet(
            steps = listOf(name),
            onBackRequested = { calls += "back $name" },
            onDismissRequest = { calls += "request $name"; NativeDismissResult.Refused },
            dismissButtonTitle = null,
            environment = rememberNativePresentationEnvironment { it() },
            presented = name in open,
            onDismissed = { calls += "dismissed $name" },
        ) { Alert("Inside") }
        else -> Alert(name)
    }

    @Composable
    private fun Alert(name: String) {
        if (name !in open) return
        NativeAlertDialog(
            title = if (name == "Lower") lowerTitle else name,
            text = null,
            confirm = NativeDialogAction("OK") { answer(name, "OK") },
            additional = NativeDialogAction("More") { answer(name, "More") },
            dismiss = NativeDialogAction("Cancel", NativeDialogActionStyle.Cancel) { answer(name, "Cancel") },
            onDismissRequest = { calls += "request $name" },
        )
    }

    private fun answer(name: String, button: String) {
        calls += "$button $name"
        open -= name
    }
}
