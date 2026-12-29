package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun SpacingDemonstration() {
    CobraTheme(applyMaterialTheme = false) {
        val spacing = CobraTheme.spacing
        val colors = CobraTheme.colors
        val typography = CobraTheme.typography
        Column(
            Modifier.fillMaxWidth().padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Spacing", style = MaterialTheme.typography.titleMedium)
            Text(
                "Screen horizontal: ${formatDp(spacing.screenHorizontal)}",
                style = typography.secondary,
                color = colors.secondaryLabel,
            )
            Text(
                "Section vertical: ${formatDp(spacing.sectionVertical)}",
                style = typography.secondary,
                color = colors.secondaryLabel,
            )
            Text(
                "List item horizontal: ${formatDp(spacing.listItemHorizontal)}",
                style = typography.secondary,
                color = colors.secondaryLabel,
            )
            val pageShape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .testTag("spacing-page-frame")
                    .clip(pageShape)
                    .background(colors.groupedBackground)
                    .border(1.dp, colors.separator, pageShape)
                    .padding(horizontal = spacing.screenHorizontal, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(spacing.sectionVertical),
            ) {
                SpacingSection(
                    tag = "spacing-section-1",
                    rows = listOf("spacing-row-1-1" to "Team details", "spacing-row-1-2" to "Training schedule"),
                    itemHorizontal = spacing.listItemHorizontal,
                )
                SpacingSection(
                    tag = "spacing-section-2",
                    rows = listOf("spacing-row-2-1" to "Notifications", "spacing-row-2-2" to "Privacy"),
                    itemHorizontal = spacing.listItemHorizontal,
                )
            }
        }
    }
}

@Composable
private fun SpacingSection(tag: String, rows: List<Pair<String, String>>, itemHorizontal: Dp) {
    val colors = CobraTheme.colors
    val typography = CobraTheme.typography
    val sectionShape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .testTag(tag)
            .clip(sectionShape)
            .background(colors.secondaryGroupedBackground),
    ) {
        rows.forEachIndexed { index, (rowTag, label) ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = itemHorizontal),
                    color = colors.separator,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .testTag(rowTag)
                    .padding(horizontal = itemHorizontal, vertical = 12.dp),
            ) {
                Text(
                    label,
                    style = typography.body,
                    color = colors.label,
                    modifier = Modifier.testTag("$rowTag-text"),
                )
            }
        }
    }
}

private fun formatDp(value: Dp): String {
    val rounded = value.value.roundToInt()
    return if (abs(value.value - rounded) < 0.05f) {
        "$rounded dp"
    } else {
        val tenths = (value.value * 10f).roundToInt()
        "${tenths / 10}.${abs(tenths % 10)} dp"
    }
}
