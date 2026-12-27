package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cobra.ui.CobraTheme
import cobra.ui.NativeDismissResult
import cobra.ui.NativePresentationEnvironment
import cobra.ui.NativeStepPresentation
import cobra.ui.NativeStepSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.coroutines.flow.MutableStateFlow
import platform.UIKit.UIViewController

/** What a step shows, and the state of the lifecycle it gets. */
public class FullScreenFlowStep(
    public val lifecycle: String,
    public val value: Int,
    /** The Material colours it is drawn with, which the caller's page chooses. */
    public val callerIsDark: Boolean,
    /** With a theme that reads the setting inside `themedRoot`. */
    public val ownIsDark: Boolean,
)

/** A full-screen flow over a magenta page, a colour that no step uses. */
public class FullScreenFlowProbe {
    public var steps: List<String> by mutableStateOf(listOf("First"))

    /** The labels that assistive technologies reach, as the app finds them. */
    public var reach: () -> String = { "" }
    private var reached: String by mutableStateOf("")
    public var isOpen: Boolean by mutableStateOf(true)

    /** The caller's own choice of theme. Null follows the system. */
    public var forcedDark: Boolean? by mutableStateOf(null)

    /** Gives the steps an owner of the caller that is only created, in place of the page's own. */
    public var usesOwnLifecycle: Boolean by mutableStateOf(false)
    private val values = MutableStateFlow(0)
    private val shown = mutableMapOf<String, FullScreenFlowStep>()

    public fun send(value: Int) { values.value = value }

    public fun step(name: String): FullScreenFlowStep? = shown[name]

    public fun createScreen(): UIViewController = createCobraUIContentController {
        val callerIsDark = forcedDark ?: isSystemInDarkTheme()
        Box(Modifier.fillMaxSize().background(Color.Magenta)) {
            Button(onClick = { isOpen = true }, Modifier.safeDrawingPadding()) { Text("The page below") }
        }
        val page = rememberNativePresentationEnvironment { body ->
            // The colours come from the page. CobraTheme reads the setting itself.
            MaterialTheme(if (callerIsDark) darkColorScheme() else lightColorScheme()) {
                CobraTheme(darkTheme = forcedDark, applyMaterialTheme = false) { body() }
            }
        }
        val own = remember { CreatedOwner() }
        NativeStepSheet(
            steps = steps,
            onBackRequested = { steps = steps.dropLast(1) },
            onDismissRequest = { isOpen = false; NativeDismissResult.Accepted },
            stepTitle = { it },
            dismissButtonTitle = "Close",
            environment = if (usesOwnLifecycle) {
                NativePresentationEnvironment(page.viewModelStoreOwner, own, page.themedRoot)
            } else {
                page
            },
            presentation = NativeStepPresentation.FullScreen,
            presented = isOpen,
        ) { name ->
            val value by values.collectAsStateWithLifecycle()
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
            val step = FullScreenFlowStep(lifecycle.name, value, MaterialTheme.colorScheme.surface.luminance() < 0.5f, CobraTheme.appearance.isDark)
            SideEffect { shown[name] = step }
            // The second step is green, so that a screenshot shows how far it has come.
            val ground = if (name == "Second") Modifier.background(Color.Green) else Modifier
            Column(ground.fillMaxSize()) {
                Text("$name shows $value")
                Text("Lifecycle: ${step.lifecycle}, the page's theme: ${if (step.callerIsDark) "dark" else "light"}")
                Button(onClick = { steps = steps + "Second" }, enabled = name == "First") { Text("Next") }
                Button(onClick = { reached = reach() }) { Text("Check") }
                Text("Reached: $reached")
            }
        }
    }
}

private class CreatedOwner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
}
