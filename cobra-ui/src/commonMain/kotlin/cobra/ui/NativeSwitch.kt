package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * An on/off switch drawn by the platform: a `UISwitch` on iOS and a Material 3 switch on Android.
 *
 * The app owns the value. [onCheckedChange] gets the value the person asks for, and the switch goes back to
 * [checked] if the app does not take it.
 *
 * - [onCheckedChange]: `null` makes the switch display only. It then takes no touches and a screen reader does not
 *   find it. Use that in a row that is one control with its text, with `Modifier.toggleable` on the row.
 * - [enabled]: `false` draws the platform's disabled look and ignores touches.
 * - [contentDescription]: what a screen reader reads. With an [onCheckedChange] it must not be null or blank.
 *   Without one it is not used.
 *
 * On iOS a switch that is on has the accent that the app passed to the nearest [CobraTheme], or else the green of
 * UIKit. On Android the colours are those of the `MaterialTheme` around the call.
 */
@Composable
public fun NativeSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    require(onCheckedChange == null || !contentDescription.isNullOrBlank()) {
        "A switch with an onCheckedChange needs a contentDescription"
    }
    PlatformSwitch(checked, onCheckedChange, modifier, enabled, contentDescription)
}

@Composable
internal expect fun PlatformSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    enabled: Boolean,
    contentDescription: String?,
)

/**
 * The one action a mounted switch gives its platform. It reads the current callback, and calls nothing while the
 * switch is disabled or after it has left the screen, however late the platform delivers the change.
 */
internal class NativeSwitchAction {
    private var current: ((Boolean) -> Unit)? = null

    fun update(onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean) {
        current = onCheckedChange.takeIf { enabled }
    }

    fun retire() {
        current = null
    }

    operator fun invoke(checked: Boolean) {
        current?.invoke(checked)
    }
}
