package cobra.navigation

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay

/**
 * Draws [host]. A window of 840 dp or wider has room for the list and the detail, so give it the full width.
 *
 * @param emptyDetail the content beside the list while no item is selected.
 * @param entryDecorators keep the state of each page. Your own list replaces the default, so include
 *   [rememberSaveableStateHolderNavEntryDecorator] in it.
 * @param content draws the list, the detail and the pages above it.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun <K : NavKey> CobraListDetail(
    host: CobraListDetailHost<K>,
    emptyDetail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    entryDecorators: List<NavEntryDecorator<K>> = listOf(rememberSaveableStateHolderNavEntryDecorator()),
    content: @Composable (K) -> Unit,
) {
    val directive = calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2()).withoutAutoFocus()
    val wide = directive.maxHorizontalPartitions > 1
    // Before the pages are drawn, so that they never show a Back button for the other layout.
    val layout = remember(host) { CobraListDetailLayoutMount(host) }
    layout.wide = wide
    host.updateLayout(layout, wide)
    val entries = host.navigation.compose.entries(
        metadata = { index ->
            if (index == 0) ListDetailSceneStrategy.listPane { emptyDetail() } else ListDetailSceneStrategy.detailPane()
        },
        content = content,
    )
    val beside = rememberListDetailSceneStrategy<K>(
        // Back closes the pages above the detail one by one. With the list beside it, the detail itself stays.
        backNavigationBehavior =
            if (entries.size > 2) BackNavigationBehavior.PopLatest else BackNavigationBehavior.PopUntilScaffoldValueChange,
        directive = directive,
    )
    NavDisplay(
        entries = rememberDecoratedNavEntries(entries = entries, entryDecorators = entryDecorators),
        modifier = modifier,
        sceneStrategies = listOf(beside, SinglePaneSceneStrategy()),
        onBack = host.navigation::onBack,
    )
}

/** The library focuses the detail when the list comes beside it, and a text field there would open the keyboard. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private fun PaneScaffoldDirective.withoutAutoFocus() = PaneScaffoldDirective(
    maxHorizontalPartitions, horizontalPartitionSpacerSize, maxVerticalPartitions, verticalPartitionSpacerSize,
    defaultPanePreferredWidth, defaultPanePreferredHeight, excludedBounds, shouldAutoFocusCurrentDestination = false,
)

private class CobraListDetailLayoutMount(private val host: CobraListDetailHost<*>) : RememberObserver {
    var wide: Boolean = false
    override fun onRemembered() { host.ensureLayout(this, wide) }
    override fun onForgotten() { host.clearLayout(this) }
    override fun onAbandoned() { host.clearLayout(this) }
}
