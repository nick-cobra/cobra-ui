package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import cobra.ui.CobraTheme
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeButton
import cobra.ui.NativeButtonStyle
import cobra.ui.NativeDialogAction
import cobra.ui.NativeSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import platform.UIKit.UIViewController

private val AppAccent = Color(0xFF0052CC)

/** A page under an alert and a sheet. A test opens them and changes the page's theme. */
public class AccentProbe {
    public var dark: Boolean by mutableStateOf(false)

    /** The page passes an accent of its own. */
    public var ownAccent: Boolean by mutableStateOf(false)
    public var alert: Boolean by mutableStateOf(false)
    public var sheet: Boolean by mutableStateOf(false)

    /** What the page's theme last gave, the accent as ARGB. */
    public var shownDark: Boolean = false
        private set
    public var shownAccent: String = ""
        private set

    public fun createPage(): UIViewController = createCobraUIContentController {
        CobraTheme(darkTheme = dark, accent = AppAccent.takeIf { ownAccent }) {
            val accent = CobraTheme.colors.accent
            val isDark = CobraTheme.appearance.isDark
            SideEffect {
                shownAccent = accent.toArgb().toHexString()
                shownDark = isDark
            }
            // At the top, clear of the alert.
            Column(
                Modifier.fillMaxSize().background(CobraTheme.colors.background).safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                NativeButton("Save", {}, style = NativeButtonStyle.Prominent)
                Text("Text in the accent", color = accent)
            }
        }
        if (alert) {
            NativeAlertDialog("Alert", null, NativeDialogAction("OK") { alert = false }, onDismissRequest = {})
        }
        if (sheet) {
            NativeSheet({ sheet = false }, rememberNativePresentationEnvironment { it() }) { Text("Sheet") }
        }
    }
}
