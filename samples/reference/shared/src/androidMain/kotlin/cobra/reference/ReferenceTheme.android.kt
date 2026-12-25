package cobra.reference

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val light = lightColorScheme(
    primary = Color(0xFF1F6A4C), onPrimary = Color.White,
    secondaryContainer = Color(0xFFCFE9DA), onSecondaryContainer = Color(0xFF0A2016),
    background = Color(0xFFF6FBF6), surface = Color(0xFFF6FBF6), surfaceContainer = Color(0xFFE8F0E9),
    surfaceContainerHigh = Color(0xFFE2EBE4),
)
private val dark = darkColorScheme(
    primary = Color(0xFF8DD5B0), onPrimary = Color(0xFF003824),
    secondaryContainer = Color(0xFF354B40), onSecondaryContainer = Color(0xFFCFE9DA),
    background = Color(0xFF0F1511), surface = Color(0xFF0F1511), surfaceContainer = Color(0xFF1B211D),
    surfaceContainerHigh = Color(0xFF262C28),
)

@Composable
internal actual fun ReferenceTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
