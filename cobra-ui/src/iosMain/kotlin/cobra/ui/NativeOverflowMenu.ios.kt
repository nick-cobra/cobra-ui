package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIAction
import platform.UIKit.UIBackgroundConfiguration
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIButtonTypeCustom
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchCancel
import platform.UIKit.UIControlEventTouchDown
import platform.UIKit.UIMenu
import platform.UIKit.UIMenuElementAttributesDestructive
import platform.UIKit.UIMenuElementAttributesDisabled
import platform.UIKit.UIMenuElementState
import platform.UIKit.UIMenuOptionsDisplayInline
import platform.UIKit.accessibilityLabel
import platform.UIKit.isAccessibilityElement

private const val NATIVE_MENU_BUTTON_SIZE = 48.0

// UIKit chooses element order from presentation direction; preserve the supplied item order.

@OptIn(ExperimentalForeignApi::class)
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

    NativeMenuAnchor(
        contentDescription = contentDescription,
        items = items,
        selectedIndicator = selectedIndicator,
        modifier = modifier.size(48.dp),
        menuKey = menuKey,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        nativeAccessibilityEnabled = nativeAccessibilityEnabled,
    ) {
        if (nativeAccessibilityEnabled) {
            Box(Modifier.clearAndSetSemantics {}) { icon() }
        } else {
            icon()
        }
    }
}

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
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
    val currentContentDescription = rememberUpdatedState(contentDescription)
    val currentItems = rememberUpdatedState(items)
    val currentMenuKey = rememberUpdatedState(menuKey)
    val currentExpanded = rememberUpdatedState(expanded)
    val currentOnExpandedChange = rememberUpdatedState(onExpandedChange)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (items.isNotEmpty()) {
            val host = remember(nativeAccessibilityEnabled) {
                IosNativeOverflowMenuHost(
                    nativeAccessibilityEnabled = nativeAccessibilityEnabled,
                    itemProvider = { currentItems.value },
                    menuKeyProvider = { currentMenuKey.value },
                    expandedProvider = { currentExpanded.value },
                    onExpandedChange = { currentOnExpandedChange.value?.invoke(it) },
                )
            }

            DisposableEffect(host) {
                onDispose { host.dispose() }
            }

            UIKitView(
                // An overlay conforms to caller content. Measuring it with fillMaxSize would consume
                // the row's remaining width before weighted siblings can be measured.
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.02f),
                properties = UIKitInteropProperties(isNativeAccessibilityEnabled = nativeAccessibilityEnabled),
                factory = { host.view },
                update = { host.update(currentContentDescription.value) },
            )
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal class IosNativeOverflowMenuHost(
    private val nativeAccessibilityEnabled: Boolean,
    private val itemProvider: () -> List<NativeMenuItem>,
    private val menuKeyProvider: () -> String,
    private val expandedProvider: () -> Boolean?,
    private val onExpandedChange: (Boolean) -> Unit,
) {
    val button = UIButton.buttonWithType(UIButtonTypeCustom).apply {
        showsMenuAsPrimaryAction = true
    }
    val view = button.apply {
        backgroundColor = UIColor.clearColor
        button.setFrame(CGRectMake(0.0, 0.0, NATIVE_MENU_BUTTON_SIZE, NATIVE_MENU_BUTTON_SIZE))
    }

    private var lastSignature: List<MenuItemSignature> = emptyList()
    private var currentMenu: UIMenu? = null
    private var menuGeneration = 0
    private var menuPresented = false
    private val touchDownAction: UIAction = UIAction.actionWithHandler { _ ->
        menuPresented = true
        onExpandedChange(true)
    }
    private val touchCancelAction: UIAction = UIAction.actionWithHandler { _ ->
        menuPresented = false
        onExpandedChange(false)
    }

    init {
        button.addAction(
            action = touchDownAction,
            forControlEvents = UIControlEventTouchDown,
        )
        button.addAction(
            action = touchCancelAction,
            forControlEvents = UIControlEventTouchCancel,
        )
        update(contentDescription = null)
    }

    fun update(contentDescription: String?) {
        if (nativeAccessibilityEnabled) {
            button.isAccessibilityElement = true
            button.accessibilityLabel = contentDescription
        }
        val currentItems = itemProvider()
        val signature = signatureOf(currentItems)
        if (expandedProvider() == false) {
            dismissMenu()
        }
        if (signature == lastSignature) return

        dismissMenu()
        menuGeneration += 1
        val generation = menuGeneration
        currentMenu = UIMenu.menuWithTitle(
            title = "",
            children = menuChildren(currentItems, generation),
        )
        button.menu = currentMenu
        button.configuration = UIButtonConfiguration.plainButtonConfiguration().apply {
            background = UIBackgroundConfiguration.clearConfiguration()
            image = null
            title = contentDescription
            baseForegroundColor = UIColor.blackColor
        }
        button.backgroundColor = UIColor.clearColor
        lastSignature = signature
    }

    fun dispose() {
        menuGeneration += 1
        dismissMenu()
        button.removeAction(touchDownAction, forControlEvents = UIControlEventTouchDown)
        button.removeAction(touchCancelAction, forControlEvents = UIControlEventTouchCancel)
        button.menu = null
        currentMenu = null
    }

    private fun signatureOf(menuItems: List<NativeMenuItem>): List<MenuItemSignature> {
        val currentMenuKey = menuKeyProvider()
        return menuItems.map { item ->
            MenuItemSignature(
                menuKey = currentMenuKey,
                id = item.id,
                label = item.label,
                dividerBefore = item.dividerBefore,
                destructive = item.destructive,
                enabled = item.enabled,
                secondaryLabel = item.secondaryLabel,
                selected = item.selected,
                symbol = item.icon?.symbol,
            )
        }
    }

    private fun dismissMenu() {
        if (!menuPresented) return
        menuPresented = false
        button.menu = null
        button.menu = currentMenu
        onExpandedChange(false)
    }

    private fun menuChildren(menuItems: List<NativeMenuItem>, generation: Int): List<*> {
        val groups = mutableListOf<MutableList<UIAction>>()
        menuItems.forEachIndexed { index, item ->
            if (item.dividerBefore && index > 0) {
                groups.add(mutableListOf())
            }
            val precedingEqualIds = menuItems.take(index).count { it.id == item.id }
            val action = UIAction.actionWithTitle(
                title = item.label,
                image = item.icon?.systemImage(),
                identifier = null,
                handler = { _ ->
                    val currentItems = itemProvider()
                    // The composition can already have other items before update() builds their menu.
                    if (signatureOf(currentItems) != lastSignature) return@actionWithTitle
                    val currentItem = resolveNativeMenuItem(
                        currentItems = currentItems,
                        actionItemId = item.id,
                        actionGeneration = generation,
                        currentGeneration = menuGeneration,
                        precedingEqualIds = precedingEqualIds,
                    ) ?: return@actionWithTitle
                    menuPresented = false
                    onExpandedChange(false)
                    currentItem.onClick()
                },
            )
            item.secondaryLabel?.let { secondaryLabel ->
                action.setSubtitle(secondaryLabel)
            }
            action.attributes = when {
                item.destructive && !item.enabled ->
                    UIMenuElementAttributesDestructive or UIMenuElementAttributesDisabled
                item.destructive -> UIMenuElementAttributesDestructive
                !item.enabled -> UIMenuElementAttributesDisabled
                else -> 0u
            }
            action.state = if (item.selected) {
                UIMenuElementState.UIMenuElementStateOn
            } else {
                UIMenuElementState.UIMenuElementStateOff
            }
            if (groups.isEmpty()) groups.add(mutableListOf())
            groups.last().add(action)
        }

        return if (groups.size == 1) {
            groups.single()
        } else {
            groups.map { group ->
                UIMenu.menuWithTitle(
                    title = "",
                    image = null,
                    identifier = null,
                    options = UIMenuOptionsDisplayInline,
                    children = group,
                )
            }
        }
    }
}

private data class MenuItemSignature(
    val menuKey: String,
    val id: String,
    val label: String,
    val dividerBefore: Boolean,
    val destructive: Boolean,
    val enabled: Boolean,
    val secondaryLabel: String?,
    val selected: Boolean,
    val symbol: String?,
)
