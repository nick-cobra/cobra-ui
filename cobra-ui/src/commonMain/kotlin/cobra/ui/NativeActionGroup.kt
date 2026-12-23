package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp

/**
 * Actions side by side with equal sizes, or stacked in the declared order when they do not fit.
 *
 * Each direct child of [content] is one action, such as a [NativeButton]. The actions are side by side
 * when an equal share of the width is enough for the widest of them, which for a button is its label on
 * one line. The group decides again when its width, a label or the text size changes, and keeps the same
 * actions.
 *
 * The group fills the width it is offered. With no limit on the width, the actions are side by side, each
 * as wide as the widest.
 *
 * Side by side, every action gets the largest height that one of them asks for. Stacked, each keeps its own
 * height, up to the largest that it asks for, and the group is as high as it told a parent that asked. For
 * buttons and text these are their usual heights. An action that takes less than it asks for leaves the rest
 * free at the end of the group.
 *
 * Screen readers read the actions in the declared order. An action that is not itself the button or the text,
 * but a container around it such as `Box`, `Row` or `Column`, needs `Modifier.semantics { isTraversalGroup = true }`
 * for that. Without it, what is inside is read by its place on the screen.
 *
 * A height that the caller sets applies to side by side actions and to a single action. Stacked actions keep
 * their own heights, so they can end before the group does or go past it.
 *
 * - [spacing]: the space between the actions in both arrangements.
 * - [content]: actions that answer Compose's intrinsic size queries and keep to the size they are given.
 *   Buttons, text, `Row`, `Column` and `Box` do. `BoxWithConstraints`, lazy lists and other content built
 *   on `SubcomposeLayout` do not, and fail with Compose's own error.
 */
@Composable
public fun NativeActionGroup(
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    // Without its own group, a screen reader takes the direction of the whole screen instead of this part of it.
    Layout(content, modifier.semantics { isTraversalGroup = true }, ActionGroupMeasurePolicy(spacing))
}

private data class ActionGroupMeasurePolicy(private val spacing: Dp) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        if (measurables.isEmpty()) return layout(constraints.minWidth, constraints.minHeight) {}
        val oneRow = widthSideBySide(measurables)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.constrainWidth(oneRow)
        if (measurables.size > 1 && width < oneRow) {
            // Each keeps its own height, up to the largest that it asks for. That limit gives a `Column` with a weight
            // something to share. An action is asked before it is measured: when it was asked again afterwards, the group
            // did not decide again after a label changed.
            val limits = measurables.map { it.maxIntrinsicHeight(width) }
            val height = constraints.constrainHeight(limits.sum() + gaps(measurables))
            val actions = measurables.mapIndexed { index, action -> action.measure(Constraints(width, width, maxHeight = limits[index])) }
            return layout(width, height) {
                actions.fold(0) { y, action ->
                    action.placeRelative(0, y)
                    y + action.height + spacing.roundToPx()
                }
            }
        }
        val share = share(measurables, width)
        val height = constraints.constrainHeight(heightAt(measurables, width))
        val actions = measurables.map { it.measure(Constraints.fixed(share, height)) }
        return layout(width, height) {
            // Pixels that equal shares leave over go to the spaces, so that the last action ends at the edge.
            val spaces = actions.lastIndex.coerceAtLeast(1)
            actions.forEachIndexed { index, action -> action.placeRelative(index * (width - share) / spaces, 0) }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.minIntrinsicWidth(Constraints.Infinity) } ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        widthSideBySide(measurables)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightAt(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightAt(measurables, width)

    private fun Density.widthSideBySide(actions: List<IntrinsicMeasurable>): Int =
        actions.size * (actions.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0) + gaps(actions)

    /** The height that the group has at this width, and tells a parent that asks: from the largest that each action asks for. */
    private fun Density.heightAt(actions: List<IntrinsicMeasurable>, width: Int): Int {
        if (actions.isEmpty()) return 0
        if (width < widthSideBySide(actions)) return actions.sumOf { it.maxIntrinsicHeight(width) } + gaps(actions)
        val share = share(actions, if (width == Constraints.Infinity) widthSideBySide(actions) else width)
        return actions.maxOf { it.maxIntrinsicHeight(share) }
    }

    private fun Density.share(actions: List<*>, width: Int): Int = (width - gaps(actions)) / actions.size

    private fun Density.gaps(actions: List<*>): Int = spacing.roundToPx() * (actions.size - 1).coerceAtLeast(0)
}
