package cobra.sample

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.NativeDismissResult
import cobra.ui.NativeSheet
import cobra.ui.NativeSheetBackground
import cobra.ui.NativeSheetDetent
import cobra.ui.NativeStepPresentation
import cobra.ui.NativeStepSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.coroutines.delay
import platform.UIKit.UIAlertController
import platform.UIKit.UIViewController
import platform.UIKit.navigationController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

/** Alerts and sheets that stay up for as long as [open] names them, so a test decides what closes and when. */
@OptIn(ExperimentalNativeApi::class)
public class StackedDismissalProbe {
    public var open: Set<String> by mutableStateOf(emptySet())
    public var lowerTitle: String by mutableStateOf("Lower")
    public var flowSteps: List<String> by mutableStateOf(listOf("First"))
    public var stepsAreComposed: Boolean by mutableStateOf(true)
    public var flowIsFullScreen: Boolean by mutableStateOf(false)
    public var flowIsHalfHeight: Boolean by mutableStateOf(false)
    public var overTitle: String? by mutableStateOf("Close")
    public var overIsMaterial: Boolean by mutableStateOf(false)

    /** How often UIKit was asked to present something, where the app counts it. */
    public var requests: Int by mutableStateOf(0)

    /** The last [overIsMaterial] that has reached the library. One that changes back before the next frame never does. */
    public var overWasGivenMaterial: Boolean = false
        private set
    private val drafts = mutableMapOf<String, MutableState<String>>()
    private val pages = mutableListOf<Pair<String, WeakReference<UIViewController>>>()
    private val controllers = mutableMapOf<String, WeakReference<UIViewController>>()
    private val calls = mutableStateListOf<String>()

    /** Every callback the library has run, in order. */
    public val received: List<String> get() = calls.toList()

    /** The text in the field of [page], which only the composition of that page remembers. */
    public fun draft(page: String): String? = drafts[page]?.value

    public fun write(text: String, page: String) { drafts.getValue(page).value = text }

    /** The controller that shows [page], a step of "Flow" or a sheet with a text field. */
    public fun controller(page: String): UIViewController? = controllers[page]?.get()

    /** The name of the sheet with a text field that [controller] presents. */
    public fun sheetName(controller: UIViewController): String? = pages.firstOrNull { (_, page) ->
        page.get().let { it == controller || it?.navigationController == controller }
    }?.first

    /**
     * A screen that owns [names]. "Sheet" and the step sheet "Steps" have the alert "Inside", the sheet "Child"
     * and the step sheet "Child steps". "Over" and the step sheet "Flow" have a text field, and "Over" has the sheet
     * "Nested". Any other is an alert.
     */
    public fun createScreen(names: List<String>): UIViewController = createCobraUIContentController {
        MaterialTheme {
            Column(Modifier.safeDrawingPadding()) {
                Text("Received: ${calls.joinToString()}")
                Text("Directly over this: ${rememberOverThis().joinToString()}")
                Text("Presentations asked for: $requests")
            }
            names.forEach { Presentation(it) }
        }
    }

    /**
     * The names of those that have come to rest directly over this screen, in turn. An upper one is named only
     * once the lower one has left and it has returned itself.
     */
    @Composable
    private fun rememberOverThis(): List<String> {
        val names = remember { mutableStateListOf<String>() }
        val screen = LocalUIViewController.current
        LaunchedEffect(screen) {
            var last: UIViewController? = null
            while (true) {
                val over = screen.presentedViewController
                if (over != null && over != last && !over.isBeingPresented() && !over.isBeingDismissed()) {
                    last = over
                    names += (over as? UIAlertController)?.title ?: sheetName(over) ?: "Sheet"
                }
                delay(50)
            }
        }
        return names
    }

    @Composable
    private fun Presentation(name: String) = when (name) {
        "Sheet" -> if (name in open) {
            NativeSheet({ calls += "request $name" }, rememberNativePresentationEnvironment { it() }) {
                Inside()
            }
        } else Unit
        "Over" -> {
            SheetWithField(name, dismissButtonTitle = overTitle, material = overIsMaterial) { SheetWithField("Nested") }
            // After the sheet, so its own effect has run.
            LaunchedEffect(overIsMaterial) { overWasGivenMaterial = overIsMaterial }
        }
        "Flow" -> NativeStepSheet(
            steps = flowSteps,
            onBackRequested = { calls += "back $name" },
            onDismissRequest = { calls += "request $name"; open -= name; NativeDismissResult.Accepted },
            dismissButtonTitle = "Close",
            environment = rememberNativePresentationEnvironment { it() },
            presentation = if (flowIsFullScreen) {
                NativeStepPresentation.FullScreen
            } else {
                NativeStepPresentation.Sheet(if (flowIsHalfHeight) NativeSheetDetent.Medium else NativeSheetDetent.Large)
            },
            presented = name in open,
            onDismissed = { calls += "dismissed $name" },
        ) { step -> Field(name, page = step) }
        "Steps" -> if (stepsAreComposed) NativeStepSheet(
            steps = listOf(name),
            onBackRequested = { calls += "back $name" },
            onDismissRequest = { calls += "request $name"; NativeDismissResult.Refused },
            dismissButtonTitle = null,
            environment = rememberNativePresentationEnvironment { it() },
            presented = name in open,
            onDismissed = { calls += "dismissed $name" },
        ) { Inside() } else Unit
        else -> Alert(name)
    }

    @Composable
    private fun Inside() {
        Alert("Inside")
        SheetWithField("Child")
        val steps = "Child steps"
        NativeStepSheet(
            steps = listOf(steps),
            onBackRequested = { calls += "back $steps" },
            onDismissRequest = { calls += "request $steps"; NativeDismissResult.Refused },
            dismissButtonTitle = null,
            environment = rememberNativePresentationEnvironment { it() },
            presented = steps in open,
            onDismissed = { calls += "dismissed $steps" },
        ) { Field(steps) }
    }

    @Composable
    private fun SheetWithField(
        name: String, dismissButtonTitle: String? = null, material: Boolean = false, inside: @Composable () -> Unit = {},
    ) {
        if (name !in open) return
        NativeSheet(
            onDismissRequest = { calls += "request $name"; open -= name },
            environment = rememberNativePresentationEnvironment { it() },
            dismissButtonTitle = dismissButtonTitle,
            background = if (material) NativeSheetBackground.SystemMaterial else NativeSheetBackground.Opaque,
        ) {
            Field(name)
            inside()
        }
    }

    @Composable
    private fun Field(sheet: String, page: String = sheet) {
        val draft = remember { mutableStateOf("") }
        val controller = LocalUIViewController.current
        DisposableEffect(draft) {
            drafts[page] = draft
            pages += sheet to WeakReference(controller)
            controllers[page] = WeakReference(controller)
            onDispose { if (drafts[page] === draft) drafts -= page }
        }
        OutlinedTextField(draft.value, { draft.value = it }, label = { Text("Draft $page") }, singleLine = true)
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
