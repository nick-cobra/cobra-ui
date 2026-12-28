package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp

@Composable
actual fun NativeOverflowMenu(
    icon: @Composable () -> Unit,
    contentDescription: String,
    items: List<NativeMenuItem>,
    selectedIndicator: @Composable () -> Unit,
    modifier: Modifier,
    menuKey: String,
    expanded: Boolean?,
    onExpandedChange: ((Boolean) -> Unit)?,
    nativeAccessibilityEnabled: Boolean,
) {
    if (items.isEmpty()) return

    var internalExpanded by remember { mutableStateOf(false) }

    NativeMenuAnchor(
        contentDescription = contentDescription,
        items = items,
        selectedIndicator = selectedIndicator,
        menuKey = menuKey,
        expanded = expanded ?: internalExpanded,
        onExpandedChange = { isExpanded ->
            internalExpanded = isExpanded
            onExpandedChange?.invoke(isExpanded)
        },
    ) {
        IconButton(
            onClick = {
                internalExpanded = true
                onExpandedChange?.invoke(true)
            },
            modifier = modifier,
        ) {
            icon()
        }
    }
}

@Composable
actual fun NativeMenuAnchor(
    contentDescription: String,
    items: List<NativeMenuItem>,
    selectedIndicator: @Composable () -> Unit,
    modifier: Modifier,
    menuKey: String,
    expanded: Boolean?,
    onExpandedChange: ((Boolean) -> Unit)?,
    nativeAccessibilityEnabled: Boolean,
    content: @Composable () -> Unit,
) {
    var internalExpanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        content()
        if (items.isNotEmpty()) {
            DropdownMenu(
                expanded = expanded ?: internalExpanded,
                onDismissRequest = {
                    internalExpanded = false
                    onExpandedChange?.invoke(false)
                },
            ) {
                items.forEachIndexed { index, item ->
                    if (item.dividerBefore && index > 0) {
                        HorizontalDivider()
                    }
                    // Material gives an icon another colour than its text.
                    val textColor = when {
                        !item.enabled -> MenuDefaults.itemColors().disabledTextColor
                        item.destructive -> MaterialTheme.colorScheme.error
                        else -> MenuDefaults.itemColors().textColor
                    }
                    DropdownMenuItem(
                        leadingIcon = item.icon?.let { icon -> { NativeIconImage(icon, 24.sp, tint = textColor) } },
                        text = {
                            Column {
                                Text(
                                    text = item.label,
                                    color = textColor,
                                )
                                item.secondaryLabel?.let { secondaryLabel ->
                                    Text(
                                        text = secondaryLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.enabled) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            LocalContentColor.current
                                        },
                                    )
                                }
                            }
                        },
                        enabled = item.enabled,
                        onClick = {
                            internalExpanded = false
                            onExpandedChange?.invoke(false)
                            item.onClick()
                        },
                        modifier = item.testTag?.let { tag -> Modifier.testTag(tag) } ?: Modifier,
                        trailingIcon = if (item.selected) {
                            {
                                Box(item.testTag?.let { Modifier.testTag("$it-check") } ?: Modifier) {
                                    selectedIndicator()
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}
