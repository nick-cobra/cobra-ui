package cobra.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp

/**
 * The trailing part of a [CobraListItem].
 *
 * - [None]: nothing after the title.
 * - [Disclosure]: on iOS, a disclosure chevron; on Android, nothing, matching Android settings.
 * - [Checkmark]: a trailing checkmark in the platform's accent or role colour. Also marks the row
 *   as selected for screen readers, matching UIKit's checkmark accessory.
 * - [Value]: a secondary text value, optionally followed by a disclosure chevron on iOS. Moves below
 *   the title when both do not fit on one line.
 * - [Switch]: a display-only [NativeSwitch] driven by tapping or activating the whole row.
 */
@Stable
public sealed interface CobraListItemTrailing {
    public data object None : CobraListItemTrailing

    public data object Disclosure : CobraListItemTrailing

    public data object Checkmark : CobraListItemTrailing

    @Immutable
    public class Value(
        public val text: String,
        public val disclosure: Boolean = false,
    ) : CobraListItemTrailing {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Value && text == other.text && disclosure == other.disclosure)

        override fun hashCode(): Int = 31 * text.hashCode() + disclosure.hashCode()

        override fun toString(): String = "Value(text=$text, disclosure=$disclosure)"
    }

    @Stable
    public class Switch(
        public val checked: Boolean,
        public val onChange: (Boolean) -> Unit,
    ) : CobraListItemTrailing {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Switch && checked == other.checked && onChange == other.onChange)

        override fun hashCode(): Int = 31 * checked.hashCode() + onChange.hashCode()

        override fun toString(): String = "Switch(checked=$checked)"
    }
}

/**
 * A group of [CobraListItem] rows with an optional [header] and [footer].
 *
 * - **iOS:** draws an inset grouped card using [CobraTheme.colors], [CobraTheme.typography] and
 *   [CobraTheme.spacing]. Each direct child of [content] is one row, with a hairline separator
 *   between rows starting at each row's title and none above the first or below the last.
 * - **Android:** lays out the section in the surrounding Material 3 theme without separators.
 *
 * Screen readers expose [header] as a heading.
 */
@Composable
public fun CobraSection(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable () -> Unit,
) {
    PlatformCobraSection(modifier = modifier, header = header, footer = footer, content = content)
}

/**
 * One list or settings row drawn in Compose to match the current platform.
 *
 * - **iOS:** inset grouped row with [CobraTheme.colors], [CobraTheme.typography] and
 *   [CobraTheme.spacing]. Leading [icon] glyphs use [CobraTheme.colors] accent (or destructive /
 *   tertiary label when destructive or disabled), matching UIKit's `UIListContentConfiguration`.
 * - **Android:** Material 3 `ListItem` using the surrounding `MaterialTheme`. Leading [icon] glyphs
 *   follow Material 3 `ListItem` leading-icon colours.
 * - A row with [CobraListItemTrailing.Switch] toggles the switch on tap, so passing [onClick]
 *   together with [CobraListItemTrailing.Switch] throws an [IllegalArgumentException].
 * - A row without [onClick] or [CobraListItemTrailing.Switch] does not react to touch.
 * - When [trailing] is [CobraListItemTrailing.Value], the value moves below [title] when both do
 *   not fit on one line.
 */
@Composable
public fun CobraListItem(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: NativeIcon? = null,
    trailing: CobraListItemTrailing = CobraListItemTrailing.None,
    role: NativeButtonRole = NativeButtonRole.Normal,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    require(onClick == null || trailing !is CobraListItemTrailing.Switch) {
        "A CobraListItem with a Switch trailing part cannot also have onClick"
    }
    PlatformCobraListItem(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        icon = icon,
        trailing = trailing,
        role = role,
        selected = selected,
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
internal expect fun PlatformCobraSection(
    modifier: Modifier,
    header: String?,
    footer: String?,
    content: @Composable () -> Unit,
)

@Composable
internal expect fun PlatformCobraListItem(
    title: String,
    modifier: Modifier,
    subtitle: String?,
    icon: NativeIcon?,
    trailing: CobraListItemTrailing,
    role: NativeButtonRole,
    selected: Boolean,
    enabled: Boolean,
    onClick: (() -> Unit)?,
)

/** Role of a text element inside [CobraSection] or [CobraListItem], used by internal layout tests. */
internal enum class ListItemTextSlot { Header, Footer, Title, Subtitle, Value }

/** Records text layout and coordinates for tests verifying overflow, ellipsis and containment. */
internal interface ListItemLayoutObserver {
    fun onTextLayout(slot: ListItemTextSlot, text: String, result: TextLayoutResult)
    fun onTextCoordinates(slot: ListItemTextSlot, text: String, coordinates: LayoutCoordinates)
    fun onRowCoordinates(title: String, coordinates: LayoutCoordinates)
    fun onSectionCoordinates(coordinates: LayoutCoordinates)
    fun onSeparators(yPositions: List<Int>, startInsets: List<Int>) {}
}

internal val LocalListItemLayoutObserver: ProvidableCompositionLocal<ListItemLayoutObserver?> =
    staticCompositionLocalOf { null }

internal fun Modifier.observeTextBounds(
    observer: ListItemLayoutObserver?,
    slot: ListItemTextSlot,
    text: String,
): Modifier = if (observer == null) {
    this
} else {
    onPlaced { observer.onTextCoordinates(slot, text, it) }
        .onGloballyPositioned { observer.onTextCoordinates(slot, text, it) }
}

internal fun Modifier.observeRowBounds(
    observer: ListItemLayoutObserver?,
    title: String,
): Modifier = if (observer == null) {
    this
} else {
    onPlaced { observer.onRowCoordinates(title, it) }
        .onGloballyPositioned { observer.onRowCoordinates(title, it) }
}

internal fun Modifier.observeSectionBounds(
    observer: ListItemLayoutObserver?,
): Modifier = if (observer == null) {
    this
} else {
    onPlaced { observer.onSectionCoordinates(it) }
        .onGloballyPositioned { observer.onSectionCoordinates(it) }
}

/**
 * Lays out [title], an optional [subtitle], and an optional [value].
 *
 * When [value] is present, [title] and [value] stay side by side on one line as long as their
 * single-line intrinsic widths plus [valueHorizontalGap] fit in the available width; otherwise
 * [value] moves below [title] (and [subtitle] when present) so every string keeps full width.
 */
@Composable
internal fun TitleValueSubtitleLayout(
    hasSubtitle: Boolean,
    hasValue: Boolean,
    modifier: Modifier = Modifier,
    valueHorizontalGap: Dp = 12.dp,
    verticalGap: Dp = 2.dp,
    title: @Composable () -> Unit,
    subtitle: (@Composable () -> Unit)? = null,
    value: (@Composable () -> Unit)? = null,
) {
    Layout(
        content = {
            title()
            if (hasSubtitle && subtitle != null) subtitle()
            if (hasValue && value != null) value()
        },
        modifier = modifier.fillMaxWidth(),
        measurePolicy = TitleValueSubtitleMeasurePolicy(
            hasSubtitle = hasSubtitle && subtitle != null,
            hasValue = hasValue && value != null,
            valueHorizontalGap = valueHorizontalGap,
            verticalGap = verticalGap,
        ),
    )
}

private data class TitleValueSubtitleMeasurePolicy(
    private val hasSubtitle: Boolean,
    private val hasValue: Boolean,
    private val valueHorizontalGap: Dp,
    private val verticalGap: Dp,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val titleM = measurables[0]
        val subtitleM = if (hasSubtitle) measurables[1] else null
        val valueM = if (hasValue) measurables[if (hasSubtitle) 2 else 1] else null
        val hGap = valueHorizontalGap.roundToPx()
        val vGap = verticalGap.roundToPx()

        if (valueM == null) {
            val childConstraints = Constraints(maxWidth = constraints.maxWidth)
            val titleP = titleM.measure(childConstraints)
            val subtitleP = subtitleM?.measure(childConstraints)
            val contentWidth = maxOf(titleP.width, subtitleP?.width ?: 0)
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.constrainWidth(contentWidth)
            val contentHeight = titleP.height + if (subtitleP != null) vGap + subtitleP.height else 0
            val height = constraints.constrainHeight(contentHeight)
            return layout(width, height) {
                titleP.placeRelative(0, 0)
                subtitleP?.placeRelative(0, titleP.height + vGap)
            }
        }

        val titleOneLine = titleM.maxIntrinsicWidth(Constraints.Infinity)
        val valueOneLine = valueM.maxIntrinsicWidth(Constraints.Infinity)
        val sideBySideWidth = titleOneLine + hGap + valueOneLine
        val availableWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.constrainWidth(sideBySideWidth)
        val fitsSideBySide = !constraints.hasBoundedWidth || sideBySideWidth <= availableWidth

        if (fitsSideBySide) {
            val valueP = valueM.measure(Constraints(maxWidth = valueOneLine.coerceAtMost(availableWidth)))
            val titleMax = (availableWidth - valueP.width - hGap).coerceAtLeast(0)
            val titleP = titleM.measure(Constraints(maxWidth = titleMax))
            val subtitleP = subtitleM?.measure(Constraints(maxWidth = availableWidth))
            val topHeight = maxOf(titleP.height, valueP.height)
            val totalHeight = topHeight + if (subtitleP != null) vGap + subtitleP.height else 0
            val height = constraints.constrainHeight(totalHeight)
            return layout(availableWidth, height) {
                titleP.placeRelative(0, (topHeight - titleP.height) / 2)
                valueP.placeRelative(availableWidth - valueP.width, (topHeight - valueP.height) / 2)
                subtitleP?.placeRelative(0, topHeight + vGap)
            }
        }

        val childConstraints = Constraints(maxWidth = availableWidth)
        val titleP = titleM.measure(childConstraints)
        val subtitleP = subtitleM?.measure(childConstraints)
        val valueP = valueM.measure(childConstraints)
        val ySubtitle = titleP.height + vGap
        val yValue = if (subtitleP != null) ySubtitle + subtitleP.height + vGap else titleP.height + vGap
        val totalHeight = yValue + valueP.height
        val height = constraints.constrainHeight(totalHeight)
        return layout(availableWidth, height) {
            titleP.placeRelative(0, 0)
            subtitleP?.placeRelative(0, ySubtitle)
            valueP.placeRelative(0, yValue)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        measurables.maxOf { it.minIntrinsicWidth(height) }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
        val titleW = measurables[0].maxIntrinsicWidth(height)
        val subtitleW = if (hasSubtitle) measurables[1].maxIntrinsicWidth(height) else 0
        if (!hasValue) return maxOf(titleW, subtitleW)
        val valueW = measurables[if (hasSubtitle) 2 else 1].maxIntrinsicWidth(height)
        return maxOf(titleW + valueHorizontalGap.roundToPx() + valueW, subtitleW)
    }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        intrinsicHeight(measurables, width)

    private fun IntrinsicMeasureScope.intrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val titleM = measurables[0]
        val subtitleM = if (hasSubtitle) measurables[1] else null
        val valueM = if (hasValue) measurables[if (hasSubtitle) 2 else 1] else null
        val hGap = valueHorizontalGap.roundToPx()
        val vGap = verticalGap.roundToPx()
        if (valueM == null) {
            val tH = titleM.maxIntrinsicHeight(width)
            val sH = subtitleM?.maxIntrinsicHeight(width)
            return tH + if (sH != null) vGap + sH else 0
        }
        val titleOneLine = titleM.maxIntrinsicWidth(Constraints.Infinity)
        val valueOneLine = valueM.maxIntrinsicWidth(Constraints.Infinity)
        val fitsSideBySide = width == Constraints.Infinity || titleOneLine + hGap + valueOneLine <= width
        if (fitsSideBySide) {
            val vW = if (width == Constraints.Infinity) valueOneLine else valueOneLine.coerceAtMost(width)
            val tW = if (width == Constraints.Infinity) titleOneLine else (width - vW - hGap).coerceAtLeast(0)
            val topH = maxOf(titleM.maxIntrinsicHeight(tW), valueM.maxIntrinsicHeight(vW))
            val sH = subtitleM?.maxIntrinsicHeight(width)
            return topH + if (sH != null) vGap + sH else 0
        }
        val tH = titleM.maxIntrinsicHeight(width)
        val sH = subtitleM?.maxIntrinsicHeight(width)
        val vH = valueM.maxIntrinsicHeight(width)
        return tH + vGap + (if (sH != null) sH + vGap else 0) + vH
    }
}

/** Checkmark glyph drawn on Android when [CobraListItemTrailing.Checkmark] is used. */
internal val ListItemCheckmarkVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "CobraListItemCheckmark",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(5f, 12.5f)
        lineTo(10f, 17.5f)
        lineTo(19.5f, 7f)
    }.build()
}
