package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier

/** One option of a [NativeSegmentedControl]. The [id] stays the same when the [label] or the order changes. */
@Immutable
public data class NativeSegment(public val id: String, public val label: String)

/**
 * A choice of one from two to five [segments], drawn by the platform: a `UISegmentedControl` on iOS and Material 3
 * single-choice segmented buttons on Android.
 *
 * The app owns the selection. A tap on another segment calls [onSelected] with its ID, and the control keeps showing
 * [selectedId] until the app passes the new one. A tap on the selected segment calls nothing.
 *
 * With `null` as [selectedId], no segment is selected, as for a question without an answer yet. A tap never goes back
 * to that. Only the app can.
 *
 * Every segment has the same width. The control is as wide as its labels need unless [modifier] sets a width.
 *
 * [enabled] applies to the whole control: `false` draws the platform's disabled look and ignores taps.
 *
 * @throws IllegalArgumentException if there are fewer than two or more than five segments, if two of them have the
 * same ID, or if none has a [selectedId] that is not `null`.
 */
@Composable
public expect fun NativeSegmentedControl(
    segments: List<NativeSegment>,
    selectedId: String?,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)

internal fun requireSegments(segments: List<NativeSegment>, selectedId: String?) {
    val ids = segments.map { it.id }
    require(ids.size in 2..5) { "A segmented control has two to five segments, not ${ids.size}" }
    require(ids.distinct().size == ids.size) { "Segment IDs must be unique: $ids" }
    require(selectedId == null || selectedId in ids) { "The selected ID $selectedId is not one of $ids" }
}
