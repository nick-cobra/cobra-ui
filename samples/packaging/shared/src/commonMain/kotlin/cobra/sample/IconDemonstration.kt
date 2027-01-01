package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.NativeButton
import cobra.ui.NativeButtonRole
import cobra.ui.NativeButtonStyle
import cobra.ui.NativeIcon
import cobra.ui.NativeIconButton

private class IconExample(
    val label: String,
    val spoken: String,
    val icon: NativeIcon,
    val style: NativeButtonStyle,
    val role: NativeButtonRole = NativeButtonRole.Normal,
    val enabled: Boolean = true,
    val busy: Boolean = false,
)

private val IconExamples = listOf(
    IconExample("Share list", "Share", SampleIcons.Share, NativeButtonStyle.Standard),
    IconExample("Send list", "Send", SampleIcons.Send, NativeButtonStyle.Prominent),
    IconExample("Clear list", "Clear", SampleIcons.Delete, NativeButtonStyle.Standard, NativeButtonRole.Destructive),
    IconExample("Delete list", "Delete", SampleIcons.Delete, NativeButtonStyle.Prominent, NativeButtonRole.Destructive),
    IconExample("Rename list", "Rename", SampleIcons.Edit, NativeButtonStyle.Plain),
    IconExample("Erase list", "Erase", SampleIcons.Delete, NativeButtonStyle.Plain, NativeButtonRole.Destructive),
    IconExample("Export list", "Export", SampleIcons.Share, NativeButtonStyle.Plain, enabled = false),
    IconExample("Empty list", "Empty", SampleIcons.Delete, NativeButtonStyle.Plain, NativeButtonRole.Destructive, enabled = false),
    IconExample("Submit list", "Submit", SampleIcons.Send, NativeButtonStyle.Plain, busy = true),
    IconExample("Wipe list", "Wipe", SampleIcons.Delete, NativeButtonStyle.Plain, NativeButtonRole.Destructive, busy = true),
    IconExample("Edit list", "Edit", SampleIcons.Edit, NativeButtonStyle.Standard, enabled = false),
    IconExample("Post list", "Post", SampleIcons.Send, NativeButtonStyle.Prominent, busy = true),
)

/** The menu further up shows icons too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IconDemonstration() {
    CobraTheme(applyMaterialTheme = false) {
        Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Buttons with icons", style = MaterialTheme.typography.titleMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2,
            ) {
                for (example in IconExamples) with(example) {
                    NativeButton(label, {}, Modifier, style, role, enabled, busy, busyLabel = "Working", icon)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (example in IconExamples) with(example) {
                    NativeIconButton(icon, spoken, {}, Modifier, style, role, enabled, busy, busyLabel = "Working")
                }
            }
        }
    }
}
