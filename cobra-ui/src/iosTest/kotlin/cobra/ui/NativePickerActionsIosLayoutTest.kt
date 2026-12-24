package cobra.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate

class NativePickerActionsIosLayoutTest : NativePickerActionsLayoutTest() {
    override val confirm = "Done"

    @Composable
    override fun Picker(confirm: String, clear: String?, onPicked: (LocalDate) -> Unit) = IosDatePickerContent(
        initial = LocalDate(2026, 8, 14), labels = NativePickerLabels(confirm = "", cancel = "", done = confirm),
        clearActionLabel = clear, onClear = {}, onPicked = onPicked,
    ) { _, _ -> }

    @Composable
    override fun EarlierRow(confirm: String, clear: String?) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (clear != null) TextButton({}) { Text(clear) }
            Spacer(Modifier.weight(1f))
            TextButton({}) { Text(confirm) }
        }
    }

    override fun top(button: Rect, content: Rect) = button.top - content.top
}
