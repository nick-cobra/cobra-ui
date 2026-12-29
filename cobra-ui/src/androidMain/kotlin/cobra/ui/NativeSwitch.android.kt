package cobra.ui

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics

@Composable
internal actual fun PlatformSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    enabled: Boolean,
    contentDescription: String?,
) {
    if (onCheckedChange == null) {
        Switch(checked, onCheckedChange = null, modifier, enabled = enabled)
        return
    }
    val action = remember { NativeSwitchAction() }
    SideEffect { action.update(onCheckedChange, enabled) }
    DisposableEffect(action) {
        onDispose(action::retire)
    }
    val spoken = modifier.semantics {
        this.contentDescription = contentDescription.orEmpty()
        // A screen reader can keep Material's own action after the switch is removed. This one calls nothing then.
        onClick { action(!checked); enabled }
    }
    Switch(checked, onCheckedChange = { action(it) }, spoken, enabled = enabled)
}
