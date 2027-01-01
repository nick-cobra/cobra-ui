package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    icon: NativeIcon?,
): Unit = MaterialButton(label, icon, iconOnly = false, onClick, modifier, style, role, enabled, busy, busyLabel)

@Deprecated("For apps compiled before the button had an icon", level = DeprecationLevel.HIDDEN)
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
): Unit = MaterialButton(label, icon = null, iconOnly = false, onClick, modifier, style, role, enabled, busy, busyLabel)

@Composable
internal actual fun PlatformIconButton(
    icon: NativeIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier,
    style: NativeButtonStyle,
    role: NativeButtonRole,
    enabled: Boolean,
    busy: Boolean,
    busyLabel: String?,
): Unit = MaterialButton(contentDescription, icon, iconOnly = true, onClick, modifier, style, role, enabled, busy, busyLabel)

/** With [iconOnly], only a screen reader gets the [label]. */
@Composable
private fun MaterialButton(
    label: String,
    icon: NativeIcon?,
    iconOnly: Boolean,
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
    // Without a smallest width of its own, a button takes Material's, which is wider than a round one.
    val smallest = if (iconOnly) Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp) else Modifier.heightIn(min = 48.dp)
    val sized = modifier.then(smallest).semantics {
        if (iconOnly) contentDescription = label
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
    // FilledTonalButton and TextButton are Button with these values. One call keeps the same button, and a screen
    // reader's place on it, when the style changes.
    Button(
        onClick = { action() },
        modifier = sized,
        enabled = acceptsTaps,
        shape = if (iconOnly) CircleShape else RoundedCornerShape(nativeButtonCornerRadius()),
        colors = colors,
        elevation = when (style) {
            NativeButtonStyle.Standard -> ButtonDefaults.filledTonalButtonElevation()
            NativeButtonStyle.Prominent -> ButtonDefaults.buttonElevation()
            NativeButtonStyle.Plain -> null
        },
        contentPadding = when {
            iconOnly -> PaddingValues(12.dp)
            style == NativeButtonStyle.Plain ->
                if (icon != null) ButtonDefaults.TextButtonWithIconContentPadding else ButtonDefaults.TextButtonContentPadding
            icon != null -> ButtonDefaults.ButtonWithIconContentPadding
            else -> ButtonDefaults.ContentPadding
        },
    ) { NativeButtonContent(label, icon, iconOnly, busy) }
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
        NativeButtonStyle.Plain -> when (role) {
            NativeButtonRole.Normal -> ButtonDefaults.textButtonColors()
            NativeButtonRole.Destructive -> ButtonDefaults.textButtonColors(contentColor = scheme.error)
        }
    }
}

@Composable
private fun NativeButtonContent(label: String, icon: NativeIcon?, iconOnly: Boolean, busy: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        // An undrawn label keeps the button's size and is still read out. A transparent one would not be.
        val drawn = if (busy) Modifier.drawWithContent {} else Modifier
        if (icon == null) {
            Text(label, drawn, textAlign = TextAlign.Center)
        } else if (iconOnly) {
            NativeIconImage(icon, 24.sp, drawn)
        } else {
            Row(drawn, verticalAlignment = Alignment.CenterVertically) {
                NativeIconImage(icon, 18.sp)
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(label, Modifier.weight(1f, fill = false), textAlign = TextAlign.Center)
            }
        }
        if (busy) {
            Box(Modifier.matchParentSize().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.requiredSize(20.dp), LocalContentColor.current, strokeWidth = 2.dp)
            }
        }
    }
}

/** A [size] in `sp` makes the icon grow with the text. The text beside it, or the button itself, is what gets read. */
@Composable
internal fun NativeIconImage(
    icon: NativeIcon,
    size: TextUnit,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Icon(icon.image, contentDescription = null, modifier.size(with(LocalDensity.current) { size.toDp() }), tint)
}
