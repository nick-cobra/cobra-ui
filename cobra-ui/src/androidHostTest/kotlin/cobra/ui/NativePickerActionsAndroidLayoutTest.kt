package cobra.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativePickerActionsAndroidLayoutTest : NativePickerActionsLayoutTest() {
    override val confirm = "Apply"

    @Composable
    override fun Picker(confirm: String, clear: String?, onPicked: (LocalDate) -> Unit) = NativeDatePickerContent(
        initial = LocalDate(2026, 8, 14), labels = NativePickerLabels(confirm = confirm, cancel = "", done = ""),
        clearActionLabel = clear, onClear = {}, onPicked = onPicked,
    )

    @Composable
    override fun EarlierRow(confirm: String, clear: String?) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            if (clear != null) TextButton({}) { Text(clear) }
            TextButton({}) { Text(confirm) }
        }
    }

    override fun top(button: Rect, content: Rect) = button.top - content.bottom
}
