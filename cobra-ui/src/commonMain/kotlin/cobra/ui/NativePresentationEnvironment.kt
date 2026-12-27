package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/** Deliberate cross-root values. Platform input, focus and window locals stay with each root. */
public class NativePresentationEnvironment(
    public val viewModelStoreOwner: ViewModelStoreOwner,
    public val lifecycleOwner: LifecycleOwner,
    public val themedRoot: @Composable (content: @Composable () -> Unit) -> Unit,
)

/** Capture the current feature owners, and supply a theme that can observe its own live settings. */
@Composable
public fun rememberNativePresentationEnvironment(
    themedRoot: @Composable (content: @Composable () -> Unit) -> Unit,
): NativePresentationEnvironment {
    val storeOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "Native presentations require a host ViewModelStoreOwner"
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    return remember(storeOwner, lifecycleOwner, themedRoot) {
        NativePresentationEnvironment(storeOwner, lifecycleOwner, themedRoot)
    }
}

/**
 * What a sheet or picker uses when its caller passes no environment: the current feature owners and the theme around
 * this call, live. That is the nearest [CobraTheme], and the colours, typography and shapes of the `MaterialTheme`.
 * Pass an environment of your own for other owners, for another theme in the sheet, or to provide composition locals
 * of the app there: on iOS a sheet does not get those by itself.
 */
@Composable
public fun rememberNativePresentationEnvironment(): NativePresentationEnvironment =
    rememberNativePresentationEnvironment(rememberCallerTheme())

/** Applies the theme around this call to another place. What it returns stays the same while the theme changes. */
@Composable
internal expect fun rememberCallerTheme(): @Composable (content: @Composable () -> Unit) -> Unit
