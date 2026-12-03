package cobra.sample

import androidx.compose.runtime.Composable

/** UIKit draws the step bar and owns Back. */
@Composable
internal actual fun StepFlowBackHandler(enabled: Boolean, onBack: () -> Unit): Unit = Unit
