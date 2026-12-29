package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/**
 * Export a concrete caller-owned factory from the consumer's single umbrella framework.
 *
 * The page keeps Compose's default, `OnFocusBehavior.FocusableAboveKeyboard`: when the keyboard covers part of the
 * focused field, the whole page moves up. A page that does nothing about the keyboard needs this.
 *
 * A page that ends at the keyboard itself, for example with `safeDrawingPadding()`, does not. There, a field taller than
 * the space above the keyboard moves the page behind the status bar and leaves a gap. Create the controller of such a
 * page with `ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing })` instead. The setting is
 * experimental in Compose.
 */
fun createCobraUIContentController(content: @Composable () -> Unit): UIViewController =
    ComposeUIViewController(content = content)
