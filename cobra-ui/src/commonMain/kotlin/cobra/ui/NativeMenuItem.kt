package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * One action in a platform overflow menu.
 *
 * The caller supplies labels, permitted actions, ordering, separators, and callbacks for
 * every platform. The host chooses the platform-native menu surface.
 *
 * [id] defaults to [label]. Items with equal labels need their own IDs if their order can change.
 *
 * Android draws the [icon] before the label. On iOS the system decides its place: before the label from iOS 26,
 * and after it on earlier versions.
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
    val icon: NativeIcon? = null,
) {
    @Deprecated("For apps compiled before items had an icon", level = DeprecationLevel.HIDDEN)
    constructor(
        label: String,
        onClick: () -> Unit,
        id: String = label,
        dividerBefore: Boolean = false,
        destructive: Boolean = false,
        enabled: Boolean = true,
        selected: Boolean = false,
        secondaryLabel: String? = null,
        testTag: String? = null,
    ) : this(label, onClick, id, dividerBefore, destructive, enabled, selected, secondaryLabel, testTag, null)

    @Deprecated("For apps compiled before items had an icon", level = DeprecationLevel.HIDDEN)
    fun copy(
        label: String = this.label,
        onClick: () -> Unit = this.onClick,
        id: String = this.id,
        dividerBefore: Boolean = this.dividerBefore,
        destructive: Boolean = this.destructive,
        enabled: Boolean = this.enabled,
        selected: Boolean = this.selected,
        secondaryLabel: String? = this.secondaryLabel,
        testTag: String? = this.testTag,
    ): NativeMenuItem =
        NativeMenuItem(label, onClick, id, dividerBefore, destructive, enabled, selected, secondaryLabel, testTag, icon)
}

/**
 * Resolves an action against the menu state that is current when UIKit invokes it.
 *
 * UIKit can retain an action of an old menu. The generation check rejects it only once the host has rebuilt
 * or removed that menu. Until then the host must first compare the menu's current items and key itself. The
 * ID lookup avoids dispatching by the old list position after rows have been inserted or removed.
 * [precedingEqualIds] is the number of earlier items with the same ID, disabled ones included.
 */
internal fun resolveNativeMenuItem(
    currentItems: List<NativeMenuItem>,
    actionItemId: String,
    actionGeneration: Int,
    currentGeneration: Int,
    precedingEqualIds: Int = 0,
): NativeMenuItem? {
    if (actionGeneration != currentGeneration) return null
    return currentItems.filter { it.id == actionItemId }.getOrNull(precedingEqualIds)?.takeIf { it.enabled }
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
    nativeAccessibilityEnabled: Boolean = true,
)

/**
 * Platform-native menu anchored to caller-provided content. Use this for menus whose trigger is a
 * row or another existing affordance rather than the caller-supplied overflow icon.
 * On iOS, tap the anchor itself to present; externally setting expanded to true is unsupported.
 * Setting expanded to false can dismiss an open menu.
 *
 * On iOS, an action of an old menu runs the latest callback if only callbacks changed. If one anchor can
 * show different rows with the same items, give each row its own [menuKey]. The old menu then does nothing.
 *
 * With no [items] the content stays, without a menu. If you set [nativeAccessibilityEnabled] and clear the
 * semantics of [content], clear them only while there are items. Otherwise a screen reader finds nothing here.
 *
 * On Android a tap still reaches [content] with no items. Do not set [expanded] to true then, and set it to
 * false when the list becomes empty. Otherwise the menu opens by itself when items arrive.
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
