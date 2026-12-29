package cobra.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
    val cobra = theme.cobra
    val material = cobra?.material?.takeIf { it.colors === theme.colors }
    val colors = material?.let {
        val made = rememberCobraThemeState(it.arguments)
        remember(made.colors, made.appearance.isDark) {
            cobraMaterialColorScheme(made.colors, made.appearance.isDark)
        }
    }
    val state = cobra?.let { rememberCobraThemeState(it.arguments) }
    MaterialTheme(colorScheme = colors ?: theme.colors, shapes = theme.shapes, typography = theme.typography) {
        val provided = if (cobra == null || state == null) {
            emptyArray()
        } else {
            arrayOf(
                LocalCobraColors provides state.colors,
                LocalCobraTypography provides state.typography,
                LocalCobraSpacing provides state.spacing,
                LocalCobraAppearance provides state.appearance,
                LocalCobraThemeSource provides cobra.copy(material = material?.copy(colors = MaterialTheme.colorScheme)),
            )
        }
        // The content has this one place with every theme, so what it remembers is kept when the theme changes.
        CompositionLocalProvider(*provided, content = content)
    }
}

@Composable
private fun rememberCobraThemeState(arguments: CobraThemeArguments): CobraThemeState =
    rememberPlatformCobraThemeState(arguments.androidColorScheme, arguments.darkTheme, arguments.accent)
