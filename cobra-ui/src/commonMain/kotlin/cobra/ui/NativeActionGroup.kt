package cobra.ui

import androidx.compose.foundation.layout.LayoutScopeMarker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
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
 * One action can have [NativeActionGroupScope.fillRemainingWidth], such as "Continue" beside a smaller "Back".
 * Side by side, each other action then has the width it asks for, and this one the rest. They are side by side
 * while all of them have the width they ask for.
 *
 * The group fills the width it is offered. With no limit on the width, the actions are side by side, each
 * as wide as the widest, or as it asks for when one has `fillRemainingWidth`. What a smallest width leaves over
 * then goes to that one.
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
    content: @Composable NativeActionGroupScope.() -> Unit,
) {
    // Without its own group, a screen reader takes the direction of the whole screen instead of this part of it.
    Layout({ ActionGroupScope.content() }, modifier.semantics { isTraversalGroup = true }, ActionGroupMeasurePolicy(spacing))
}

@Deprecated("For apps compiled before the content had a scope", level = DeprecationLevel.HIDDEN)
@Composable
public fun NativeActionGroup(
    modifier: Modifier = Modifier,
    spacing: Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    NativeActionGroup(modifier, spacing) { content() }
}

/** What the actions of a [NativeActionGroup] can use. */
@LayoutScopeMarker
@Immutable
public sealed interface NativeActionGroupScope {
    /**
     * Gives this action the width that the others leave when they are side by side. Each other action then has
     * the width it asks for, which for a button is its label on one line.
     *
     * It is for the action itself, the direct child of the group, and for one action at most. The group throws an
     * `IllegalArgumentException` when a second one has it. It changes nothing for stacked actions or a single one.
     */
    public fun Modifier.fillRemainingWidth(): Modifier
}

private object ActionGroupScope : NativeActionGroupScope {
    override fun Modifier.fillRemainingWidth(): Modifier = this then FillRemainingWidthElement
}

private data object FillRemainingWidthElement : ModifierNodeElement<FillRemainingWidthNode>() {
    override fun create() = FillRemainingWidthNode()

    override fun update(node: FillRemainingWidthNode) = Unit
}

private class FillRemainingWidthNode : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = FillRemainingWidthElement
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
        val widths = widths(measurables, width)
        val height = constraints.constrainHeight(heightAt(measurables, width))
        val actions = measurables.mapIndexed { index, action -> action.measure(Constraints.fixed(widths[index], height)) }
        return layout(width, height) {
            // Pixels that equal shares leave over go to the spaces, so that the last action ends at the edge.
            val spaces = actions.lastIndex.coerceAtLeast(1)
            val free = width - widths.sum()
            actions.foldIndexed(0) { index, x, action ->
                // In one division, so that actions that overlap are rounded as the others are.
                action.placeRelative((x * spaces + index * free) / spaces, 0)
                x + widths[index]
            }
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

    private fun Density.widthSideBySide(actions: List<IntrinsicMeasurable>): Int {
        val asked = actions.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val equal = fillingAction(actions) == null
        return (if (equal) actions.size * (asked.maxOrNull() ?: 0) else asked.sum()) + gaps(actions)
    }

    /** The height that the group has at this width, and tells a parent that asks: from the largest that each action asks for. */
    private fun Density.heightAt(actions: List<IntrinsicMeasurable>, width: Int): Int {
        if (actions.isEmpty()) return 0
        if (width < widthSideBySide(actions)) return actions.sumOf { it.maxIntrinsicHeight(width) } + gaps(actions)
        val widths = widths(actions, if (width == Constraints.Infinity) widthSideBySide(actions) else width)
        return actions.indices.maxOf { actions[it].maxIntrinsicHeight(widths[it]) }
    }

    /** The width of each action when they are side by side in this width. */
    private fun Density.widths(actions: List<IntrinsicMeasurable>, width: Int): List<Int> {
        val free = width - gaps(actions)
        val filling = fillingAction(actions) ?: return List(actions.size) { free / actions.size }
        val others = actions.map { if (it === filling) 0 else it.maxIntrinsicWidth(Constraints.Infinity) }
        return actions.mapIndexed { index, action -> if (action === filling) free - others.sum() else others[index] }
    }

    private fun fillingAction(actions: List<IntrinsicMeasurable>): IntrinsicMeasurable? {
        val filling = actions.filter { it.parentData === FillRemainingWidthElement }
        require(filling.size <= 1) { "At most one action of a group can have fillRemainingWidth, not ${filling.size}" }
        return filling.firstOrNull()
    }

    private fun Density.gaps(actions: List<*>): Int = spacing.roundToPx() * (actions.size - 1).coerceAtLeast(0)
}
