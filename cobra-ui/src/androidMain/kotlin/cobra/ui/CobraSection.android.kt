package cobra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val DISABLED_ALPHA = 0.38f
private const val PRESSED_STATE_LAYER_ALPHA = 0.10f

@Composable
internal actual fun PlatformCobraSection(
    modifier: Modifier,
    header: String?,
    footer: String?,
    content: @Composable () -> Unit,
) {
    val observer = LocalListItemLayoutObserver.current
    val horizontal = CobraTheme.spacing.screenHorizontal
    Column(modifier.fillMaxWidth().observeSectionBounds(observer)) {
        if (header != null) {
            Text(
                text = header,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Header, header, it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontal, vertical = 8.dp)
                    .observeTextBounds(observer, ListItemTextSlot.Header, header)
                    .semantics { heading() },
            )
        }
        Column(Modifier.fillMaxWidth()) {
            content()
        }
        if (footer != null) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Footer, footer, it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontal, vertical = 8.dp)
                    .observeTextBounds(observer, ListItemTextSlot.Footer, footer),
            )
        }
    }
}

@Composable
internal actual fun PlatformCobraListItem(
    title: String,
    modifier: Modifier,
    subtitle: String?,
    icon: NativeIcon?,
    trailing: CobraListItemTrailing,
    role: NativeButtonRole,
    selected: Boolean,
    enabled: Boolean,
    onClick: (() -> Unit)?,
) {
    val observer = LocalListItemLayoutObserver.current
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val isSwitch = trailing is CobraListItemTrailing.Switch
    val isDestructive = role == NativeButtonRole.Destructive

    val clickAction = remember { NativeButtonAction() }
    val switchAction = remember { NativeSwitchAction() }
    SideEffect {
        if (trailing is CobraListItemTrailing.Switch) {
            switchAction.update(trailing.onChange, enabled)
            clickAction.retire()
        } else {
            switchAction.retire()
            if (onClick != null) clickAction.update(onClick, enabled) else clickAction.retire()
        }
    }
    DisposableEffect(clickAction, switchAction) {
        onDispose {
            clickAction.retire()
            switchAction.retire()
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val baseContainer = when {
        selected && enabled -> scheme.secondaryContainer
        selected -> scheme.secondaryContainer.copy(alpha = DISABLED_ALPHA).compositeOver(scheme.surface)
        else -> scheme.surface
    }
    val pressedTint = if (selected) scheme.onSecondaryContainer else scheme.onSurface
    val containerColor = if (isPressed && enabled) {
        pressedTint.copy(alpha = PRESSED_STATE_LAYER_ALPHA).compositeOver(baseContainer)
    } else {
        baseContainer
    }

    val baseHeadline = when {
        isDestructive -> scheme.error
        selected -> scheme.onSecondaryContainer
        else -> scheme.onSurface
    }
    val baseSupporting = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val baseLeading = when {
        isDestructive -> scheme.error
        selected -> scheme.onSecondaryContainer
        else -> scheme.onSurfaceVariant
    }
    val baseTrailing = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val baseCheckmark = when {
        isDestructive -> scheme.error
        selected -> scheme.onSecondaryContainer
        else -> scheme.primary
    }

    val headlineColor = if (enabled) baseHeadline else baseHeadline.copy(alpha = DISABLED_ALPHA)
    val supportingColor = if (enabled) baseSupporting else baseSupporting.copy(alpha = DISABLED_ALPHA)
    val leadingColor = if (enabled) baseLeading else baseLeading.copy(alpha = DISABLED_ALPHA)
    val trailingColor = if (enabled) baseTrailing else baseTrailing.copy(alpha = DISABLED_ALPHA)
    val checkmarkColor = if (enabled) baseCheckmark else baseCheckmark.copy(alpha = DISABLED_ALPHA)

    val interactionModifier = when {
        trailing is CobraListItemTrailing.Switch -> Modifier.toggleable(
            value = trailing.checked,
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { switchAction(it) },
        )
        onClick != null -> Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = { clickAction() },
        )
        else -> Modifier
    }

    val semanticsModifier = Modifier.semantics(mergeDescendants = true) {
        if (selected || trailing is CobraListItemTrailing.Checkmark) this.selected = true
        if (!enabled) disabled()
        if (trailing is CobraListItemTrailing.Value) stateDescription = trailing.text
    }

    val valueTrailing = trailing as? CobraListItemTrailing.Value
    val checkmarkSize = with(LocalDensity.current) { 24.sp.toDp() }

    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .observeRowBounds(observer, title)
            .background(containerColor)
            .then(interactionModifier)
            .then(semanticsModifier),
        supportingContent = if (valueTrailing == null && subtitle != null) {
            {
                Text(
                    text = subtitle,
                    style = typography.bodyMedium,
                    color = supportingColor,
                    onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Subtitle, subtitle, it) },
                    modifier = Modifier.observeTextBounds(observer, ListItemTextSlot.Subtitle, subtitle),
                )
            }
        } else {
            null
        },
        leadingContent = icon?.let {
            { NativeIconImage(it, 24.sp, tint = leadingColor) }
        },
        trailingContent = when (trailing) {
            CobraListItemTrailing.None,
            CobraListItemTrailing.Disclosure,
            is CobraListItemTrailing.Value,
            -> null
            CobraListItemTrailing.Checkmark -> {
                {
                    Icon(
                        imageVector = ListItemCheckmarkVector,
                        contentDescription = null,
                        modifier = Modifier.size(checkmarkSize),
                        tint = checkmarkColor,
                    )
                }
            }
            is CobraListItemTrailing.Switch -> {
                {
                    NativeSwitch(
                        checked = trailing.checked,
                        onCheckedChange = null,
                        enabled = enabled,
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = headlineColor,
            supportingColor = supportingColor,
            leadingIconColor = leadingColor,
            trailingIconColor = trailingColor,
            disabledHeadlineColor = headlineColor,
            disabledLeadingIconColor = leadingColor,
            disabledTrailingIconColor = trailingColor,
        ),
    ) {
        if (valueTrailing != null) {
            TitleValueSubtitleLayout(
                hasSubtitle = subtitle != null,
                hasValue = true,
                title = {
                    Text(
                        text = title,
                        style = typography.bodyLarge,
                        color = headlineColor,
                        onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Title, title, it) },
                        modifier = Modifier.observeTextBounds(observer, ListItemTextSlot.Title, title),
                    )
                },
                subtitle = subtitle?.let { sub ->
                    {
                        Text(
                            text = sub,
                            style = typography.bodyMedium,
                            color = supportingColor,
                            onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Subtitle, sub, it) },
                            modifier = Modifier.observeTextBounds(observer, ListItemTextSlot.Subtitle, sub),
                        )
                    }
                },
                value = {
                    Text(
                        text = valueTrailing.text,
                        style = typography.bodyMedium,
                        color = trailingColor,
                        onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Value, valueTrailing.text, it) },
                        modifier = Modifier
                            .observeTextBounds(observer, ListItemTextSlot.Value, valueTrailing.text)
                            .clearAndSetSemantics {},
                    )
                },
            )
        } else {
            Text(
                text = title,
                style = typography.bodyLarge,
                color = headlineColor,
                onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Title, title, it) },
                modifier = Modifier.observeTextBounds(observer, ListItemTextSlot.Title, title),
            )
        }
    }
}
