package cobra.reference

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import cobra.ui.CobraTheme

/** System backgrounds and labels, with app colours where small text needs more contrast than UIKit's. */
@Composable
internal actual fun ReferenceTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CobraTheme(accent = if (dark) Color(0xFF6CB2FF) else Color(0xFF0060C7)) {
        val label = CobraTheme.colors.label
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(
                onPrimary = if (dark) Color(0xFF00254D) else Color.White,
                error = if (dark) Color(0xFFFF8A80) else Color(0xFFB3261E),
                onSurfaceVariant = label.copy(alpha = 0.75f),
                outline = label.copy(alpha = 0.5f),
            ),
            content = content,
        )
    }
}
