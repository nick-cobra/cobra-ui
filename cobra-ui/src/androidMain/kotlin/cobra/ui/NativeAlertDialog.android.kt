package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp

/** Uses Material presentation, keeping three actions together when enlarged labels need a column. */
@Composable
public actual fun NativeAlertDialog(
    title: String,
    text: String?,
    confirm: NativeDialogAction,
    additional: NativeDialogAction?,
    dismiss: NativeDialogAction?,
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    androidConfirmButton: (@Composable () -> Unit)?,
    androidAdditionalButton: (@Composable () -> Unit)?,
    androidDismissButton: (@Composable () -> Unit)?,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = { Text(title) },
        text = text?.let { message ->
            {
                Text(
                    text = message,
                    // A changed message starts at its top.
                    modifier = Modifier.verticalScroll(key(message) { rememberScrollState() }),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (additional != null && dismiss != null) {
                NativeThreeActionButtons(
                    confirm = { androidConfirmButton?.invoke() ?: NativeDialogTextButton(confirm) },
                    additional = { androidAdditionalButton?.invoke() ?: NativeDialogTextButton(additional) },
                    dismiss = { androidDismissButton?.invoke() ?: NativeDialogTextButton(dismiss) },
                )
            } else {
                androidConfirmButton?.invoke() ?: NativeDialogTextButton(confirm)
            }
        },
        dismissButton = when {
            additional != null && dismiss != null -> null
            additional != null -> {
                {
                    Row {
                        androidAdditionalButton?.invoke() ?: NativeDialogTextButton(additional)
                        dismiss?.let { action ->
                            androidDismissButton?.invoke() ?: NativeDialogTextButton(action)
                        }
                    }
                }
            }
            dismiss != null -> {
                {
                    androidDismissButton?.invoke() ?: NativeDialogTextButton(dismiss)
                }
            }
            else -> null
        },
    )
}

@Composable
private fun NativeThreeActionButtons(
    confirm: @Composable () -> Unit,
    additional: @Composable () -> Unit,
    dismiss: @Composable () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Box { additional() }
            Box { dismiss() }
            Box { confirm() }
        },
    ) { measurables, constraints ->
        val buttons = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val gap = 8.dp.roundToPx()
        // Preserve Material's existing dismiss-group / confirm spacing when the row fits.
        val rowWidth = buttons.sumOf { it.width } + gap
        val row = rowWidth <= constraints.maxWidth
        val height = if (row) buttons.maxOf { it.height } else buttons.sumOf { it.height } + gap * 2
        layout(constraints.maxWidth, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            if (row) {
                var x = constraints.maxWidth - rowWidth
                buttons.forEachIndexed { index, button ->
                    button.placeRelative(x, (height - button.height) / 2)
                    x += button.width + if (index == 1) gap else 0
                }
            } else {
                var y = 0
                // Match Material's wrapped priority: confirm, then additional, then cancel.
                listOf(buttons[2], buttons[0], buttons[1]).forEach { button ->
                    button.placeRelative(constraints.maxWidth - button.width, y)
                    y += button.height + gap
                }
            }
        }
    }
}

@Composable
private fun NativeDialogTextButton(action: NativeDialogAction) {
    TextButton(
        onClick = action.onClick,
        enabled = action.enabled,
        modifier = action.modifier,
        colors = when (action.style) {
            NativeDialogActionStyle.Destructive -> ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            )
            NativeDialogActionStyle.Default,
            NativeDialogActionStyle.Cancel,
            -> ButtonDefaults.textButtonColors()
        },
    ) {
        Text(action.label)
    }
}
