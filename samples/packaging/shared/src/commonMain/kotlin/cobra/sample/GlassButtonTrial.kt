package cobra.sample

import androidx.compose.runtime.Composable

/** Opens the native button trial page. Draws nothing on Android and before iOS 26. */
@Composable
internal expect fun GlassButtonTrial(appearance: String)
