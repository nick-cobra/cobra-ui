package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
public actual fun NativeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    style: NativeButtonStyle,
    role: NativeButtonRole,
    enabled: Boolean,
    busy: Boolean,
    busyLabel: String?,
) {
    val acceptsTaps = enabled && !busy
    val action = remember { NativeButtonAction() }
    SideEffect { action.update(onClick, acceptsTaps) }
    DisposableEffect(action) {
        onDispose(action::retire)
    }
    val sized = modifier.heightIn(min = 48.dp).semantics {
        if (busy && busyLabel != null) stateDescription = busyLabel
        // Material's own action throws if it runs after the button is removed, also while the button refuses taps.
        // This one calls nothing then.
        onClick { action(); acceptsTaps }
    }
    val roleColors = nativeButtonColors(style, role)
    // Material greys a button that is not enabled. A busy one refuses taps but keeps its own colours.
    val colors = if (busy) {
        roleColors.copy(
            disabledContainerColor = roleColors.containerColor,
            disabledContentColor = roleColors.contentColor,
        )
    } else {
        roleColors
    }
    // FilledTonalButton is Button with these values. One call keeps the same button, and a screen reader's place
    // on it, when the style changes.
    val tonal = style == NativeButtonStyle.Standard
    Button(
        onClick = { action() },
        modifier = sized,
        enabled = acceptsTaps,
        shape = RoundedCornerShape(nativeButtonCornerRadius()),
        colors = colors,
        elevation = if (tonal) ButtonDefaults.filledTonalButtonElevation() else ButtonDefaults.buttonElevation(),
    ) { NativeButtonContent(label, busy) }
}

/**
 * Half the height of a button with one line, so that button is round at the ends as Material's own is. A taller one
 * keeps these corners: Material's would cut into the first and last lines of a long label.
 */
@Composable
internal fun nativeButtonCornerRadius(): Dp {
    val padding = ButtonDefaults.ContentPadding
    val lineHeight = MaterialTheme.typography.labelLarge.lineHeight
    val line = if (lineHeight.isSp) with(LocalDensity.current) { lineHeight.toDp() } else 0.dp
    return maxOf(padding.calculateTopPadding() + line + padding.calculateBottomPadding(), 48.dp) / 2
}

@Composable
private fun nativeButtonColors(style: NativeButtonStyle, role: NativeButtonRole): ButtonColors {
    val scheme = MaterialTheme.colorScheme
    return when (style) {
        NativeButtonStyle.Standard -> when (role) {
            NativeButtonRole.Normal -> ButtonDefaults.filledTonalButtonColors()
            NativeButtonRole.Destructive ->
                ButtonDefaults.filledTonalButtonColors(scheme.errorContainer, scheme.onErrorContainer)
        }
        NativeButtonStyle.Prominent -> when (role) {
            NativeButtonRole.Normal -> ButtonDefaults.buttonColors()
            NativeButtonRole.Destructive -> ButtonDefaults.buttonColors(scheme.error, scheme.onError)
        }
    }
}

@Composable
private fun NativeButtonContent(label: String, busy: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        // An undrawn label keeps the button's size and is still read out. A transparent one would not be.
        Text(label, if (busy) Modifier.drawWithContent {} else Modifier, textAlign = TextAlign.Center)
        if (busy) {
            Box(Modifier.matchParentSize().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.requiredSize(20.dp), LocalContentColor.current, strokeWidth = 2.dp)
            }
        }
    }
}
