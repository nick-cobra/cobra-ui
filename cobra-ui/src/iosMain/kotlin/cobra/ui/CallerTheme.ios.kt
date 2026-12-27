package cobra.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

private class CallerTheme(
    val colors: ColorScheme,
    val typography: Typography,
    val shapes: Shapes,
    val cobra: CobraThemeSource?,
)

/**
 * A sheet is another Compose root. Its [CobraTheme] is applied again and not copied: iOS has other greys in a sheet, and
 * makes the accent of the page behind it grey. The same goes for Material colours that the [CobraTheme] made. A
 * `MaterialTheme` of the app inside it has other colours, and those are kept.
 */
@Composable
internal actual fun rememberCallerTheme(): @Composable (content: @Composable () -> Unit) -> Unit {
    val theme by rememberUpdatedState(
        CallerTheme(
            colors = MaterialTheme.colorScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            cobra = LocalCobraThemeSource.current,
        ),
    )
    return remember { { content -> ApplyCallerTheme(theme, content) } }
}

@Composable
private fun ApplyCallerTheme(theme: CallerTheme, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = theme.colors, shapes = theme.shapes, typography = theme.typography) {
        val cobra = theme.cobra
        if (cobra == null) {
            content()
        } else {
            val madeColors = theme.colors === cobra.materialColors
            ProvideCobraTheme(cobra.arguments.copy(applyMaterialTheme = madeColors), content)
        }
    }
}
