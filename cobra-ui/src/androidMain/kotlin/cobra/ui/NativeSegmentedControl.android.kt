package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SingleChoiceSegmentedButtonRowScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
public actual fun NativeSegmentedControl(
    segments: List<NativeSegment>,
    selectedId: String?,
    onSelected: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    requireSegments(segments, selectedId)
    val corners = RoundedCornerShape(nativeButtonCornerRadius())
    // Material's row alone is as narrow as its longest word, and a segment with fewer lines is lower than the others.
    SingleChoiceSegmentedButtonRow(modifier.width(IntrinsicSize.Max).height(IntrinsicSize.Min)) {
        segments.forEachIndexed { index, segment ->
            key(segment.id) {
                // Material draws the selected segment over the others, and TalkBack would read it after them.
                Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) {
                    this@SingleChoiceSegmentedButtonRow.Segment(
                        label = segment.label,
                        testTag = segment.testTag,
                        selected = segment.id == selectedId,
                        onSelected = { onSelected(segment.id) },
                        enabled = enabled,
                        shape = SegmentedButtonDefaults.itemShape(index, segments.size, corners),
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleChoiceSegmentedButtonRowScope.Segment(
    label: String,
    testTag: String?,
    selected: Boolean,
    onSelected: () -> Unit,
    enabled: Boolean,
    shape: Shape,
) {
    val action = remember { NativeButtonAction() }
    SideEffect { action.update({ if (!selected) onSelected() }, acceptsTaps = enabled) }
    DisposableEffect(action) {
        onDispose(action::retire)
    }
    SegmentedButton(
        selected = selected,
        onClick = { action() },
        shape = shape,
        // Material's own action, which a disabled segment has too, throws if it runs after the segment is removed.
        // This one calls nothing.
        modifier = Modifier.heightIn(min = 48.dp).fillMaxHeight().semantics {
            onClick { action(); true }
            testTag?.let { this.testTag = it }
        },
        enabled = enabled,
        contentPadding = PaddingValues(8.dp),
        icon = ::NoCheckMark,
    ) {
        // A word that is wider than its segment at a large text size breaks between syllables where Android can.
        Text(label, textAlign = TextAlign.Center, style = LocalTextStyle.current.copy(hyphens = Hyphens.Auto))
    }
}

/** Material's check mark would take the room of about three letters from every label. */
@Composable
private fun NoCheckMark() = Unit
