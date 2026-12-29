package cobra.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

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
    val current by rememberUpdatedState(checked)
    val on = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val interactive = modifier.semantics {
        this.contentDescription = contentDescription.orEmpty()
        // A screen reader can keep Material's own action after the switch is removed. This one calls nothing then.
        onClick { action(!checked); enabled }
    }.pointerInput(enabled, on) {
        if (!enabled) return@pointerInput
        // Material's switch only takes taps, and drops one that ends outside it.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var vertical = false
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                // One fast move can pass the slop in both directions. A mostly vertical drag is the page's until it ends.
                val way = change.position - down.position
                if (abs(way.y) >= abs(way.x)) vertical = true
                if (!vertical) change.consume()
            } ?: return@awaitEachGesture
            val lifted = horizontalDrag(drag.id) { it.consume() }
            // The event that lifts the finger can also move it.
            val end = currentEvent.changes.firstOrNull { it.id == drag.id } ?: return@awaitEachGesture
            val moved = (end.position.x - down.position.x) * on
            if (lifted && abs(moved) > viewConfiguration.touchSlop && (moved > 0f) != current) action(!current)
        }
    }
    // An app can turn off Material's minimum touch size for its own controls.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
        Switch(checked, onCheckedChange = { action(it) }, interactive, enabled = enabled)
    }
}
