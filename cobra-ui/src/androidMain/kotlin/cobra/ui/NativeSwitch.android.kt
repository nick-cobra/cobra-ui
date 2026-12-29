package cobra.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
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
    val interactive = onCheckedChange != null
    val action = remember { NativeSwitchAction() }
    SideEffect { action.update(onCheckedChange, enabled) }
    DisposableEffect(action) {
        onDispose(action::retire)
    }
    val current by rememberUpdatedState(checked)
    val on = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val control = if (!interactive) modifier else modifier.semantics {
        this.contentDescription = contentDescription.orEmpty()
        // A screen reader can keep Material's own action after the switch is removed. This one calls nothing then.
        onClick { action(!checked); enabled }
    }.pointerInput(enabled, on) {
        if (enabled) awaitEachGesture {
            val moved = awaitSidewaysDrag() * on
            if (moved != 0f && (moved > 0f) != current) action(!current)
        }
    }
    // An app can turn off Material's minimum touch size for its own controls.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
        Switch(checked, onCheckedChange = if (interactive) ({ action(it) }) else null, control, enabled = enabled)
    }
}

/**
 * Material's switch only takes taps, and drops one that ends outside it. This takes a sideways drag from it, and
 * returns how far to the right the finger went. A tap, a cancelled drag, one that ends where it began and one that
 * starts out mostly vertical, which is the page's, return 0.
 */
private suspend fun AwaitPointerEventScope.awaitSidewaysDrag(): Float {
    // The initial pass comes before Material's own, so even a drag that only shows as the finger lifts is no tap.
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val slop = viewConfiguration.touchSlop
    var dragging = false
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return 0f
        // Compose reports a cancelled gesture as one that is already consumed.
        if (change.isConsumed) return 0f
        val (x, y) = change.position - down.position
        if (!dragging && maxOf(abs(x), abs(y)) > slop) {
            if (abs(y) >= abs(x)) {
                // The page takes a move, but not one that comes as the finger lifts. Material would call that a tap.
                if (!change.pressed) change.consume()
                return 0f
            }
            dragging = true
        }
        if (dragging) change.consume()
        if (!change.pressed) return if (dragging && abs(x) > slop) x else 0f
    }
}
