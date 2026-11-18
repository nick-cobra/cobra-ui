package cobra.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/** Refuse Hidden before the animation; filtering a later dismissal callback would hide a guarded sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public actual fun NativeSheet(
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    detent: NativeSheetDetent,
    dismissGuarded: Boolean,
    modifier: Modifier,
    dismissButtonTitle: String?,
    content: @Composable () -> Unit,
) {
    // Read through a live holder: `confirmValueChange` is invoked by the drag gesture, not by
    // recomposition, so a captured value would be whatever the guard was when the state was remembered.
    val guarded by rememberUpdatedState(dismissGuarded)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = detent.skipPartiallyExpanded,
        confirmValueChange = { target -> target != SheetValue.Hidden || !guarded },
    )

    environment.themedRoot {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            modifier = modifier,
        ) {
            // The dialog establishes its own lifecycle local before invoking this content.
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides environment.viewModelStoreOwner,
                LocalLifecycleOwner provides environment.lifecycleOwner,
            ) {
                content()
            }
        }
    }
}
