package cobra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.VerticalAlignmentLine
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import platform.UIKit.UIImageSymbolWeightRegular
import platform.UIKit.UIImageSymbolWeightSemibold

/** Distance in pixels from a row's start edge to its title, so section separators start at the title. */
internal val ListItemTitleStart: VerticalAlignmentLine = VerticalAlignmentLine(::minOf)

private const val IOS_SELECTED_ALPHA = 0.14f
private const val IOS_DISABLED_DESTRUCTIVE_ALPHA = 0.4f
private val IosRowMinHeight = 44.dp
private val IosRowVerticalPadding = 11.dp
private val IosIconMinSlotWidth = 28.dp
private val IosIconToTitleSpacing = 12.dp
private val IosTrailingAccessorySpacing = 8.dp
private val IosSwitchTrailingSpacing = 12.dp

private data class IosSeparatorSlot(val yPx: Int, val startInsetPx: Int)

private class IosSeparatorLayoutState {
    var slots: List<IosSeparatorSlot> = emptyList()
}

@Composable
internal actual fun PlatformCobraSection(
    modifier: Modifier,
    header: String?,
    footer: String?,
    content: @Composable () -> Unit,
) {
    val observer = LocalListItemLayoutObserver.current
    val colors = CobraTheme.colors
    val typography = CobraTheme.typography
    val spacing = CobraTheme.spacing
    val cardCornerRadius = if (isIos26OrLater()) 26.dp else 10.dp
    val separatorState = remember { IosSeparatorLayoutState() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.screenHorizontal)
            .observeSectionBounds(observer),
    ) {
        if (header != null) {
            BasicText(
                text = header,
                style = typography.caption.copy(color = colors.secondaryLabel),
                onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Header, header, it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.listItemHorizontal, end = spacing.listItemHorizontal, bottom = 7.dp)
                    .observeTextBounds(observer, ListItemTextSlot.Header, header)
                    .semantics { heading() },
            )
        }

        val separatorColor = colors.separator
        val defaultInset = spacing.listItemHorizontal
        Layout(
            content = content,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(cardCornerRadius))
                .background(colors.secondaryGroupedBackground)
                .drawWithContent {
                    drawContent()
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    for (slot in separatorState.slots) {
                        val inset = slot.startInsetPx.toFloat().coerceIn(0f, size.width)
                        val startX = if (rtl) 0f else inset
                        val lineWidth = (size.width - inset).coerceAtLeast(0f)
                        if (lineWidth > 0f) {
                            drawRect(
                                color = separatorColor,
                                topLeft = Offset(startX, slot.yPx.toFloat()),
                                size = Size(lineWidth, 1f),
                            )
                        }
                    }
                },
            measurePolicy = remember(defaultInset, separatorState, observer) {
                IosSectionMeasurePolicy(defaultInset, separatorState, observer)
            },
        )

        if (footer != null) {
            BasicText(
                text = footer,
                style = typography.caption.copy(color = colors.secondaryLabel),
                onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Footer, footer, it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.listItemHorizontal, end = spacing.listItemHorizontal, top = 7.dp)
                    .observeTextBounds(observer, ListItemTextSlot.Footer, footer),
            )
        }
    }
}

private class IosSectionMeasurePolicy(
    private val defaultInset: Dp,
    private val separatorState: IosSeparatorLayoutState,
    private val observer: ListItemLayoutObserver?,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        if (measurables.isEmpty()) {
            separatorState.slots = emptyList()
            observer?.onSeparators(emptyList(), emptyList())
            return layout(constraints.minWidth, constraints.minHeight) {}
        }
        val childConstraints = if (constraints.hasBoundedWidth) {
            Constraints(minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth)
        } else {
            Constraints(minWidth = constraints.minWidth, maxWidth = constraints.maxWidth)
        }
        val placeables = measurables.map { it.measure(childConstraints) }
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            constraints.constrainWidth(placeables.maxOf { it.width })
        }
        val separatorCount = (placeables.size - 1).coerceAtLeast(0)
        val totalHeight = constraints.constrainHeight(placeables.sumOf { it.height } + separatorCount)
        val defaultInsetPx = defaultInset.roundToPx()
        val slots = ArrayList<IosSeparatorSlot>(separatorCount)
        var y = 0
        for (i in placeables.indices) {
            y += placeables[i].height
            if (i < placeables.lastIndex) {
                val rawLine = placeables[i][ListItemTitleStart]
                val insetPx = if (rawLine != AlignmentLine.Unspecified) rawLine else defaultInsetPx
                slots.add(IosSeparatorSlot(yPx = y, startInsetPx = insetPx))
                y += 1
            }
        }
        separatorState.slots = slots
        observer?.onSeparators(slots.map { it.yPx }, slots.map { it.startInsetPx })
        return layout(width, totalHeight) {
            var currentY = 0
            for (i in placeables.indices) {
                placeables[i].placeRelative(0, currentY)
                currentY += placeables[i].height
                if (i < placeables.lastIndex) currentY += 1
            }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.minIntrinsicWidth(height) } ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOfOrNull { it.maxIntrinsicWidth(height) } ?: 0

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        measurables.sumOf { it.minIntrinsicHeight(width) } + (measurables.size - 1).coerceAtLeast(0)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        measurables.sumOf { it.maxIntrinsicHeight(width) } + (measurables.size - 1).coerceAtLeast(0)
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
    val colors = CobraTheme.colors
    val typography = CobraTheme.typography
    val spacing = CobraTheme.spacing
    val density = LocalDensity.current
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

    val baseBackground = when {
        selected -> colors.accent.copy(alpha = IOS_SELECTED_ALPHA).compositeOver(colors.secondaryGroupedBackground)
        else -> colors.secondaryGroupedBackground
    }
    val rowBackground = if (isPressed && enabled) {
        colors.fill.compositeOver(baseBackground)
    } else {
        baseBackground
    }

    val titleColor = when {
        !enabled && isDestructive -> colors.destructive.copy(alpha = IOS_DISABLED_DESTRUCTIVE_ALPHA)
        !enabled -> colors.tertiaryLabel
        isDestructive -> colors.destructive
        else -> colors.label
    }
    val subtitleColor = if (enabled) colors.secondaryLabel else colors.tertiaryLabel
    val valueColor = if (enabled) colors.secondaryLabel else colors.tertiaryLabel
    val leadingIconColor = when {
        !enabled -> colors.tertiaryLabel
        isDestructive -> colors.destructive
        else -> colors.accent
    }
    val checkmarkColor = when {
        !enabled -> colors.tertiaryLabel
        isDestructive -> colors.destructive
        else -> colors.accent
    }
    val chevronColor = colors.tertiaryLabel

    // Body text size in physical iOS points (typography.body already divided by fontScale, so multiply back).
    val rawBodySp = typography.body.fontSize.takeIf { it.isSpecified }?.value ?: 17f
    val safeFontScale = density.fontScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    val bodyPointSize = (rawBodySp * safeFontScale).toDouble()
        .let { if (it.isFinite()) it else 17.0 }
        .coerceIn(14.0, 60.0)
    val leadingSymbol = icon?.let {
        rememberIosSymbolBitmap(
            symbol = it.symbol,
            pointSize = (bodyPointSize * 1.05).coerceAtMost(36.0),
            weight = UIImageSymbolWeightRegular,
        )
    }
    val showsDisclosure = trailing is CobraListItemTrailing.Disclosure ||
        (trailing is CobraListItemTrailing.Value && trailing.disclosure)
    val chevronSymbol = if (showsDisclosure) {
        rememberIosSymbolBitmap(
            symbol = "chevron.forward",
            pointSize = (bodyPointSize * 0.78).coerceIn(12.0, 28.0),
            weight = UIImageSymbolWeightSemibold,
        )
    } else {
        null
    }
    val checkmarkSymbol = if (trailing is CobraListItemTrailing.Checkmark) {
        rememberIosSymbolBitmap(
            symbol = "checkmark",
            pointSize = (bodyPointSize * 0.9).coerceIn(14.0, 32.0),
            weight = UIImageSymbolWeightSemibold,
        )
    } else {
        null
    }

    val hasTrailingAccessory = when (trailing) {
        CobraListItemTrailing.None -> false
        CobraListItemTrailing.Disclosure -> chevronSymbol != null
        CobraListItemTrailing.Checkmark -> checkmarkSymbol != null
        is CobraListItemTrailing.Value -> trailing.disclosure && chevronSymbol != null
        is CobraListItemTrailing.Switch -> true
    }
    val trailingGap = if (trailing is CobraListItemTrailing.Switch) IosSwitchTrailingSpacing else IosTrailingAccessorySpacing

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

    Layout(
        content = {
            if (leadingSymbol != null) {
                Box(contentAlignment = Alignment.Center) {
                    IosSymbolIcon(leadingSymbol, tint = leadingIconColor)
                }
            }
            TitleValueSubtitleLayout(
                hasSubtitle = subtitle != null,
                hasValue = valueTrailing != null,
                title = {
                    BasicText(
                        text = title,
                        style = typography.body.copy(color = titleColor),
                        onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Title, title, it) },
                        modifier = Modifier.observeTextBounds(observer, ListItemTextSlot.Title, title),
                    )
                },
                subtitle = subtitle?.let { sub ->
                    {
                        BasicText(
                            text = sub,
                            style = typography.secondary.copy(color = subtitleColor),
                            onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Subtitle, sub, it) },
                            modifier = Modifier.observeTextBounds(observer, ListItemTextSlot.Subtitle, sub),
                        )
                    }
                },
                value = valueTrailing?.let { v ->
                    {
                        BasicText(
                            text = v.text,
                            style = typography.body.copy(color = valueColor),
                            onTextLayout = { observer?.onTextLayout(ListItemTextSlot.Value, v.text, it) },
                            modifier = Modifier
                                .observeTextBounds(observer, ListItemTextSlot.Value, v.text)
                                .clearAndSetSemantics {},
                        )
                    }
                },
            )
            if (hasTrailingAccessory) {
                Box(contentAlignment = Alignment.Center) {
                    when (trailing) {
                        CobraListItemTrailing.Disclosure ->
                            chevronSymbol?.let { IosSymbolIcon(it, tint = chevronColor, flipInRtl = true) }
                        CobraListItemTrailing.Checkmark ->
                            checkmarkSymbol?.let { IosSymbolIcon(it, tint = checkmarkColor) }
                        is CobraListItemTrailing.Value ->
                            chevronSymbol?.let { IosSymbolIcon(it, tint = chevronColor, flipInRtl = true) }
                        is CobraListItemTrailing.Switch ->
                            NativeSwitch(checked = trailing.checked, onCheckedChange = null, enabled = enabled)
                        CobraListItemTrailing.None -> Unit
                    }
                }
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .observeRowBounds(observer, title)
            .background(rowBackground)
            .then(interactionModifier)
            .then(semanticsModifier),
        measurePolicy = IosListItemMeasurePolicy(
            hasLeading = leadingSymbol != null,
            hasTrailing = hasTrailingAccessory,
            horizontalPadding = spacing.listItemHorizontal,
            trailingGap = trailingGap,
        ),
    )
}

private data class IosListItemMeasurePolicy(
    private val hasLeading: Boolean,
    private val hasTrailing: Boolean,
    private val horizontalPadding: Dp,
    private val trailingGap: Dp,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val hPad = horizontalPadding.roundToPx()
        val vPad = IosRowVerticalPadding.roundToPx()
        val minHeight = IosRowMinHeight.roundToPx()
        val iconMinSlot = IosIconMinSlotWidth.roundToPx()
        val iconGap = IosIconToTitleSpacing.roundToPx()
        val tGap = trailingGap.roundToPx()

        var index = 0
        val leadingM = if (hasLeading) measurables[index++] else null
        val contentM = measurables[index++]
        val trailingM = if (hasTrailing) measurables[index] else null

        val leadingP = leadingM?.measure(Constraints())
        val trailingP = trailingM?.measure(Constraints())
        val leadingSlot = if (leadingP != null) maxOf(leadingP.width, iconMinSlot) else 0
        val leadingTotal = if (leadingP != null) leadingSlot + iconGap else 0
        val trailingTotal = if (trailingP != null) trailingP.width + tGap else 0

        val contentConstraints = if (constraints.hasBoundedWidth) {
            val contentWidth = (constraints.maxWidth - hPad * 2 - leadingTotal - trailingTotal).coerceAtLeast(0)
            Constraints(minWidth = contentWidth, maxWidth = contentWidth)
        } else {
            Constraints()
        }
        val contentP = contentM.measure(contentConstraints)

        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            constraints.constrainWidth(hPad * 2 + leadingTotal + contentP.width + trailingTotal)
        }
        val innerHeight = maxOf(
            contentP.height,
            leadingP?.height ?: 0,
            trailingP?.height ?: 0,
        )
        val height = constraints.constrainHeight(maxOf(minHeight, innerHeight + vPad * 2))
        val titleStartPx = hPad + leadingTotal

        return layout(
            width = width,
            height = height,
            alignmentLines = mapOf(ListItemTitleStart to titleStartPx),
        ) {
            leadingP?.placeRelative(
                x = hPad + (leadingSlot - leadingP.width) / 2,
                y = (height - leadingP.height) / 2,
            )
            contentP.placeRelative(
                x = titleStartPx,
                y = (height - contentP.height) / 2,
            )
            trailingP?.placeRelative(
                x = width - hPad - trailingP.width,
                y = (height - trailingP.height) / 2,
            )
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val hPad = horizontalPadding.roundToPx()
        var index = 0
        val leadingW = if (hasLeading) maxOf(measurables[index++].minIntrinsicWidth(height), IosIconMinSlotWidth.roundToPx()) + IosIconToTitleSpacing.roundToPx() else 0
        val contentW = measurables[index++].minIntrinsicWidth(height)
        val trailingW = if (hasTrailing) measurables[index].minIntrinsicWidth(height) + trailingGap.roundToPx() else 0
        return hPad * 2 + leadingW + contentW + trailingW
    }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val hPad = horizontalPadding.roundToPx()
        var index = 0
        val leadingW = if (hasLeading) maxOf(measurables[index++].maxIntrinsicWidth(height), IosIconMinSlotWidth.roundToPx()) + IosIconToTitleSpacing.roundToPx() else 0
        val contentW = measurables[index++].maxIntrinsicWidth(height)
        val trailingW = if (hasTrailing) measurables[index].maxIntrinsicWidth(height) + trailingGap.roundToPx() else 0
        return hPad * 2 + leadingW + contentW + trailingW
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width)

    private fun IntrinsicMeasureScope.intrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val hPad = horizontalPadding.roundToPx()
        val vPad = IosRowVerticalPadding.roundToPx()
        val minHeight = IosRowMinHeight.roundToPx()
        var index = 0
        val leadingM = if (hasLeading) measurables[index++] else null
        val contentM = measurables[index++]
        val trailingM = if (hasTrailing) measurables[index] else null
        val leadingW = if (leadingM != null) maxOf(leadingM.maxIntrinsicWidth(Constraints.Infinity), IosIconMinSlotWidth.roundToPx()) + IosIconToTitleSpacing.roundToPx() else 0
        val trailingW = if (trailingM != null) trailingM.maxIntrinsicWidth(Constraints.Infinity) + trailingGap.roundToPx() else 0
        val contentWidth = if (width == Constraints.Infinity) Constraints.Infinity else (width - hPad * 2 - leadingW - trailingW).coerceAtLeast(0)
        val inner = maxOf(
            contentM.maxIntrinsicHeight(contentWidth),
            leadingM?.maxIntrinsicHeight(Constraints.Infinity) ?: 0,
            trailingM?.maxIntrinsicHeight(Constraints.Infinity) ?: 0,
        )
        return maxOf(minHeight, inner + vPad * 2)
    }
}
