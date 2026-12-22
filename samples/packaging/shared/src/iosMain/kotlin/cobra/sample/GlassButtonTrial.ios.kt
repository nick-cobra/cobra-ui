package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import cobra.ui.createCobraUIContentController
import cobra.ui.nativePresentationAppearance
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.cValue
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController

private const val ROWS = 40
private const val BUTTON_ROW = 5
private val RowColours = listOf(Color(0xFFD50000), Color(0xFF1A4BFF), Color(0xFFFFC400), Color(0xFF00893D))

@OptIn(ExperimentalForeignApi::class)
private val hasGlass = NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
    cValue<NSOperatingSystemVersion> { majorVersion = 26 },
)

@Composable
internal actual fun GlassButtonTrial(appearance: String) {
    if (!hasGlass) return
    val presenter = LocalUIViewController.current
    Button(onClick = {
        presenter.presentViewController(createGlassButtonTrialController(appearance), animated = true, completion = null)
    }) { Text("Show glass button trial") }
}

private fun createGlassButtonTrialController(appearance: String): UIViewController =
    createCobraUIContentController {
        val controller = LocalUIViewController.current
        PackagingTheme(dark = nativePresentationAppearance().dark) {
            GlassButtonTrialPage(onClose = { controller.dismissViewControllerAnimated(true, completion = null) })
        }
    }.apply {
        modalPresentationStyle = UIModalPresentationFullScreen
        overrideUserInterfaceStyle = when (appearance) {
            "Light" -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            "Dark" -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
            else -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
        }
    }

@Composable
private fun GlassButtonTrialPage(onClose: () -> Unit) {
    var fixedTaps by remember { mutableIntStateOf(0) }
    var rowTaps by remember { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.safeDrawing.asPaddingValues()) {
            items(ROWS) { row ->
                Row(
                    Modifier.fillMaxWidth().height(96.dp).background(RowColours[row % RowColours.size]).padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Row ${row + 1}", Modifier.weight(1f), color = Color.White)
                    if (row == BUTTON_ROW) TrialButton("In a row: $rowTaps taps") { rowTaps++ }
                }
            }
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
            Text("$configuration ${if (filled) "filled" else "glass"}", Modifier.background(Color.Black), Color.White)
            Button(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) { Text("Close trial") }
            TrialButton("Fixed: $fixedTaps taps", Modifier.align(Alignment.BottomCenter)) { fixedTaps++ }
        }
    }
}

// Trial switches, read from the launch environment.
private val environment = NSProcessInfo.processInfo.environment
private val configuration = environment["GLASS_TRIAL_CONFIGURATION"] as? String ?: "A"
private val filled = environment["GLASS_TRIAL_STYLE"] == "filled"

@OptIn(ExperimentalComposeUiApi::class)
private val interop = UIKitInteropProperties(
    interactionMode = if (configuration in "AB") UIKitInteropInteractionMode.Cooperative()
    else UIKitInteropInteractionMode.NonCooperative,
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = configuration in "BD",
)

@Composable
private fun TrialButton(title: String, modifier: Modifier = Modifier, onTap: () -> Unit) {
    UIKitView(
        factory = {
            UIButton.buttonWithConfiguration(
                if (filled) UIButtonConfiguration.filledButtonConfiguration()
                else UIButtonConfiguration.glassButtonConfiguration(),
                primaryAction = UIAction.actionWithHandler { onTap() },
            )
        },
        modifier = modifier.size(width = 200.dp, height = 48.dp),
        update = { button ->
            val current = button.configuration ?: return@UIKitView
            current.title = title
            button.configuration = current
        },
        properties = interop,
    )
}
