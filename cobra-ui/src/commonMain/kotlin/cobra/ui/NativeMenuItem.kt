package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * One action in a platform overflow menu.
 *
 * The caller supplies labels, permitted actions, ordering, separators, and callbacks for
 * every platform. The host chooses the platform-native menu surface.
 */
data class NativeMenuItem(
    val label: String,
    val onClick: () -> Unit,
    val id: String = label,
    val dividerBefore: Boolean = false,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val secondaryLabel: String? = null,
    val testTag: String? = null,
)

/**
 * Resolves an action against the menu state that is current when UIKit invokes it.
 *
 * UIKit can retain an old [NativeMenuItem] action while Compose has already rebuilt the owner
 * surface. The generation check rejects that stale action, and the ID lookup avoids dispatching by
 * the old list position after rows have been inserted or removed.
 */
internal fun resolveNativeMenuItem(
    currentItems: List<NativeMenuItem>,
    actionItemId: String,
    actionGeneration: Int,
    currentGeneration: Int,
): NativeMenuItem? {
    if (actionGeneration != currentGeneration) return null
    return currentItems.firstOrNull { it.id == actionItemId && it.enabled }
}

/**
 * Platform-native overflow menu. Android uses Material 3; iOS uses UIKit's UIMenu, which receives
 * the system Liquid Glass treatment on iOS 26 and the native pre-Liquid-Glass menu treatment on
 * earlier supported releases.
 */
@Composable
expect fun NativeOverflowMenu(
    icon: @Composable () -> Unit,
    contentDescription: String,
    items: List<NativeMenuItem>,
    selectedIndicator: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    menuKey: String = "",
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    nativeAccessibilityEnabled: Boolean = false,
)

/**
 * Platform-native menu anchored to caller-provided content. Use this for menus whose trigger is a
 * row or another existing affordance rather than the caller-supplied overflow icon.
 * On iOS, tap the anchor itself to present; externally setting expanded to true is unsupported.
 * Setting expanded to false can dismiss an open menu.
 */
@Composable
expect fun NativeMenuAnchor(
    contentDescription: String,
    items: List<NativeMenuItem>,
    selectedIndicator: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    menuKey: String = "",
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    nativeAccessibilityEnabled: Boolean = false,
    content: @Composable () -> Unit,
)
