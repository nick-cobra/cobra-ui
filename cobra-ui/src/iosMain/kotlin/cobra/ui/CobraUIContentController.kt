package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** Export a concrete caller-owned factory from the consumer's single umbrella framework. */
fun createCobraUIContentController(content: @Composable () -> Unit): UIViewController =
    ComposeUIViewController(content = content)
