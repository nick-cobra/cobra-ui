package cobra.sample

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
internal actual fun MenuDemonstrationTrigger(onClick: () -> Unit) {
    Button(onClick = onClick) { Text("Native menu") }
}
