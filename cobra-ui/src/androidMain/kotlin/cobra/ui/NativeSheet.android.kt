package cobra.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/** Material's own rule: Back first collapses an expanded sheet that has a partial height. */
@OptIn(ExperimentalMaterial3Api::class)
internal val SheetState.backWouldDismiss: Boolean
    get() = !(currentValue == SheetValue.Expanded && hasPartiallyExpandedState)

@Composable
public actual fun NativeSheet(
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    detent: NativeSheetDetent,
    dismissGuarded: Boolean,
    modifier: Modifier,
    dismissButtonTitle: String?,
    background: NativeSheetBackground,
    content: @Composable () -> Unit,
) {
    NativeSheet(false, onDismissRequest, environment, detent, dismissGuarded, modifier, dismissButtonTitle, background, content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public actual fun NativeSheet(
    holdDetent: Boolean,
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    detent: NativeSheetDetent,
    dismissGuarded: Boolean,
    modifier: Modifier,
    dismissButtonTitle: String?,
    background: NativeSheetBackground,
    content: @Composable () -> Unit,
) {
    // Read through a live holder: `confirmValueChange` is invoked by the drag gesture, not by
    // recomposition, so a captured value would be whatever the guard was when the state was remembered.
    val guarded by rememberUpdatedState(dismissGuarded)
    val held by rememberUpdatedState(holdDetent)
    // Material keys its saveable sheet state on the confirmation callback. Keep that
    // callback stable as the caller changes the hold, or the expanded anchor is lost.
    val activeSheet = remember(detent) { mutableStateOf<SheetState?>(null) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = detent.skipPartiallyExpanded,
        confirmValueChange = { target ->
            // Back can collapse without dismissing. Let a new sheet leave Hidden even under a hold.
            when {
                // Refuse dismissal before the animation so the sheet cannot disappear.
                target == SheetValue.Hidden -> !guarded && !held
                held -> activeSheet.value?.currentValue.let { it == null || it == SheetValue.Hidden || target == it }
                else -> true
            }
        },
    )

    SideEffect { activeSheet.value = sheetState }

    environment.themedRoot {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            sheetGesturesEnabled = !holdDetent,
            properties = ModalBottomSheetProperties(
                // Material shrinks the sheet with a Back gesture and does not undo that when the guard refuses.
                shouldDismissOnBackPress = !holdDetent && !(dismissGuarded && sheetState.backWouldDismiss),
                shouldDismissOnClickOutside = !holdDetent,
            ),
            modifier = modifier,
        ) {
            // The dialog establishes its own lifecycle local before invoking this content.
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides environment.viewModelStoreOwner,
                LocalLifecycleOwner provides environment.lifecycleOwner,
                LocalNativeSheetBackground provides background,
            ) {
                content()
            }
        }
    }
}

@Composable
public actual fun NativeSheet(
    contentHeight: NativeSheetContentHeight,
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    holdDetent: Boolean,
    dismissGuarded: Boolean,
    modifier: Modifier,
    dismissButtonTitle: String?,
    background: NativeSheetBackground,
    content: @Composable () -> Unit,
) {
    NativeSheet(holdDetent, onDismissRequest, environment, NativeSheetDetent.Large, dismissGuarded, modifier, dismissButtonTitle, background, content)
}
