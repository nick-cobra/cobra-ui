package cobra.ui

import androidx.compose.runtime.Composable

/** Android composes a sheet inside the caller's composition, so the theme around the call is there already. */
@Composable
internal actual fun rememberCallerTheme(): @Composable (content: @Composable () -> Unit) -> Unit = ::SameTheme

@Composable
private fun SameTheme(content: @Composable () -> Unit) = content()
