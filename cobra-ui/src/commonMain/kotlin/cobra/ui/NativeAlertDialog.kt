package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The semantic role a platform-native dialog gives an action. */
public enum class NativeDialogActionStyle {
    Default,
    Cancel,
    Destructive,
}

/**
 * One text action in a [NativeAlertDialog].
 *
 * [modifier] is applied by Android only, where the action is still a Compose text button. iOS owns
 * its accessibility tree through `UIAlertAction`; preserving a Compose test tag there would invent a
 * second, invisible node.
 */
public class NativeDialogAction(
    val label: String,
    val style: NativeDialogActionStyle = NativeDialogActionStyle.Default,
    val enabled: Boolean = true,
    val modifier: Modifier = Modifier,
    val onClick: () -> Unit,
)

/**
 * A plain confirmation whose container belongs to the platform.
 *
 * iOS presents a real `UIAlertController(.alert)`. Android deliberately retains Material 3's
 * `AlertDialog`, including caller-owned modifiers and destructive colours. Content must remain plain:
 * a title, optional message, confirm action, and up to two optional text actions. Composable-content
 * dialogs do not belong in this seam.
 *
 * [modifier] applies to Android only, matching [NativeSheet]'s test-tag contract. iOS alerts have no
 * Compose node and do not dismiss from a tap outside their system container.
 *
 * The `android*Button` slots are parity escape hatches for migrated callers whose shipped Material
 * action is filled, outlined, or carries a non-standard colour. iOS ignores them and uses the semantic
 * action metadata; Android invokes them verbatim so this platform-only conversion does not restyle it.
 */
@Composable
public expect fun NativeAlertDialog(
    title: String,
    text: String?,
    confirm: NativeDialogAction,
    additional: NativeDialogAction? = null,
    dismiss: NativeDialogAction? = null,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    androidConfirmButton: (@Composable () -> Unit)? = null,
    androidAdditionalButton: (@Composable () -> Unit)? = null,
    androidDismissButton: (@Composable () -> Unit)? = null,
)
