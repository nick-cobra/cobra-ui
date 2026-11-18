package cobra.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

/** Appearance observed in the current presentation root, independent of preference storage. */
public data class NativePresentationAppearance(public val dark: Boolean, public val fontScale: Float)

@Composable
public fun nativePresentationAppearance(): NativePresentationAppearance = NativePresentationAppearance(
    dark = isSystemInDarkTheme(),
    fontScale = LocalDensity.current.fontScale,
)
