package cobra.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection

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
    var dragged by remember { mutableFloatStateOf(0f) }
    val interactive = modifier.semantics {
        this.contentDescription = contentDescription.orEmpty()
        // A screen reader can keep Material's own action after the switch is removed. This one calls nothing then.
        onClick { action(!checked); enabled }
    }.draggable(
        // Material's switch only takes taps, and drops one that ends outside it.
        state = rememberDraggableState { dragged += it },
        orientation = Orientation.Horizontal,
        enabled = enabled,
        onDragStarted = { dragged = 0f },
        onDragStopped = { if (dragged != 0f && (dragged > 0f) != checked) action(!checked) },
        reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
    )
    Switch(checked, onCheckedChange = { action(it) }, interactive, enabled = enabled)
}
