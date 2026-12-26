package cobra.sample

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cobra.ui.NativeDismissResult
import cobra.ui.NativeSheetDetent
import cobra.ui.NativeStepPresentation
import cobra.ui.NativeStepSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import platform.UIKit.UIViewController

/** An open step sheet with two pushed steps. A test decides whether Back is guarded and what it does. */
public class StepBackProbe(private val fullScreen: Boolean) {
    public var guarded: Boolean by mutableStateOf(false)
    public var removesSteps: Boolean = false
    private var steps by mutableStateOf(listOf("Lists", "Items", "Date"))

    /** Every callback the library has run, in order. */
    public var received: List<String> = emptyList()
        private set

    public fun createScreen(): UIViewController = createCobraUIContentController {
        MaterialTheme {
            NativeStepSheet(
                steps = steps,
                onBackRequested = {
                    received += "back"
                    if (removesSteps) steps = steps.dropLast(1)
                },
                onDismissRequest = { received += "request"; NativeDismissResult.Refused },
                stepTitle = { it },
                dismissButtonTitle = "Close",
                environment = rememberNativePresentationEnvironment { it() },
                presentation = if (fullScreen) {
                    NativeStepPresentation.FullScreen
                } else {
                    NativeStepPresentation.Sheet(NativeSheetDetent.Large)
                },
                dismissGuarded = guarded,
            ) { Text(it) }
        }
    }
}
