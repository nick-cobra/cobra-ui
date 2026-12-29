package cobra.reference

import androidx.compose.runtime.Composable

/** Android uses the app's own Material colours. iOS follows the system colours through CobraTheme. */
@Composable
internal expect fun ReferenceTheme(content: @Composable () -> Unit)
