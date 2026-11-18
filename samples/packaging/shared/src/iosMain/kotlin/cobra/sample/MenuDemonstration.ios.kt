package cobra.sample

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics

@Composable
internal actual fun MenuDemonstrationTrigger(onClick: () -> Unit) {
    // The overlaid UIKit primary-menu button owns both touch and accessibility activation.
    Button(onClick = onClick, modifier = Modifier.clearAndSetSemantics {}) { Text("Native menu") }
}
