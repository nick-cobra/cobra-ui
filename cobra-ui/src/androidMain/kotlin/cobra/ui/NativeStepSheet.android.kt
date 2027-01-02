package cobra.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

public actual val nativeStepSheetHostsSteps: Boolean = false

/** One presentation of the sheet; a later presentation gets its own. */
@OptIn(ExperimentalMaterial3Api::class)
private class StepSheetSurface {
    var state: SheetState? = null

    /** The caller asked for this dismissal, so it neither meets the guard nor counts as the user's. */
    var hiding = false

    /**
     * The guard has allowed a Back. That is final, like a dismissal by the caller: nothing asks the guard again, and
     * no later touch or Back can stop it, so this is never reset.
     */
    var backAllowed = false

    suspend fun hide() {
        try {
            state?.hide()
        } catch (_: CancellationException) {
            // A touch can take over the animation; only the caller ending stops the removal.
            coroutineContext.ensureActive()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public actual fun <S : Any> NativeStepSheet(
    steps: List<S>,
    onBackRequested: () -> Unit,
    popGestureEnabled: Boolean,
    stepTitle: (S) -> String?,
    onDismissRequest: () -> NativeDismissResult,
    dismissButtonTitle: String?,
    environment: NativePresentationEnvironment,
    presentation: NativeStepPresentation,
    dismissGuarded: Boolean,
    confirmBeforeDismiss: Boolean,
    onDismissAttempt: () -> Unit,
    presented: Boolean,
    onDismissed: () -> Unit,
    modifier: Modifier,
    background: NativeSheetBackground,
    dismissGuard: () -> Boolean,
    stepContent: @Composable (S) -> Unit,
) {
    require(steps.isNotEmpty()) { "A step flow needs at least its root step" }
    // Live holders: Material asks about a gesture outside recomposition.
    val guarded by rememberUpdatedState(dismissGuarded)
    val liveDismissGuard by rememberUpdatedState(dismissGuard)
    val wanted by rememberUpdatedState(presented)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val currentOnDismissed by rememberUpdatedState(onDismissed)
    var shown by remember { mutableStateOf(presented) }
    var generation by remember { mutableIntStateOf(0) }
    val surface = remember(generation) { StepSheetSurface() }
    val currentSurface by rememberUpdatedState(surface)

    LaunchedEffect(Unit) {
        // Collected in turn, so a presentation asked for during a hide follows that hide's completion.
        snapshotFlow { wanted }.collect { want ->
            if (want && !shown) {
                generation++
                shown = true
            } else if (!want && shown) {
                val leaving = currentSurface
                leaving.hiding = true
                leaving.hide()
                shown = false
                currentOnDismissed()
            }
        }
    }

    if (!shown) return
    key(generation) {
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = when (presentation) {
                is NativeStepPresentation.Sheet -> presentation.detent.skipPartiallyExpanded
                NativeStepPresentation.FullScreen -> true
            },
            confirmValueChange = { target ->
                target != SheetValue.Hidden || surface.hiding || surface.backAllowed ||
                    (!guarded && !liveDismissGuard())
            },
        )
        surface.state = sheetState
        val scope = rememberCoroutineScope()
        val userDismissed = {
            if (shown && !surface.hiding) {
                shown = false
                // Material has already hidden the sheet, so the answer cannot change anything.
                currentOnDismissRequest()
                currentOnDismissed()
            }
        }
        val refusedByLiveGuard = dismissGuard()
        val refusesBack = (dismissGuarded || refusedByLiveGuard) && sheetState.backWouldDismiss
        environment.themedRoot {
            ModalBottomSheet(
                onDismissRequest = userDismissed,
                sheetState = sheetState,
                // Material shrinks the sheet with a Back gesture and does not undo that when a guard refuses.
                properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !refusesBack),
                modifier = modifier,
            ) {
                // The live guard can be released without a recomposition, so ask it again. A step's handler comes first.
                BackHandler(enabled = refusesBack && refusedByLiveGuard) {
                    scope.launch {
                        // One answer decides. Material asks when hide() starts and again while it runs, and while the
                        // sheet is still opening, a refused hide() looks like a finished one.
                        if (surface.backAllowed || guarded || liveDismissGuard()) return@launch
                        surface.backAllowed = true
                        surface.hide()
                        userDismissed()
                    }
                }
                CompositionLocalProvider(
                    LocalViewModelStoreOwner provides environment.viewModelStoreOwner,
                    LocalLifecycleOwner provides environment.lifecycleOwner,
                    LocalNativeSheetBackground provides background,
                ) {
                    val top = steps.last()
                    key(top) { stepContent(top) }
                }
            }
        }
    }
}

@Composable
public actual fun <S : Any> NativeStepSheet(
    contentHeight: NativeSheetContentHeight,
    steps: List<S>,
    onBackRequested: () -> Unit,
    popGestureEnabled: Boolean,
    stepTitle: (S) -> String?,
    onDismissRequest: () -> NativeDismissResult,
    dismissButtonTitle: String?,
    environment: NativePresentationEnvironment,
    dismissGuarded: Boolean,
    confirmBeforeDismiss: Boolean,
    onDismissAttempt: () -> Unit,
    presented: Boolean,
    onDismissed: () -> Unit,
    modifier: Modifier,
    background: NativeSheetBackground,
    dismissGuard: () -> Boolean,
    stepContent: @Composable (S) -> Unit,
) {
    NativeStepSheet(
        steps, onBackRequested, popGestureEnabled, stepTitle, onDismissRequest, dismissButtonTitle, environment,
        NativeStepPresentation.Sheet(NativeSheetDetent.Large), dismissGuarded, confirmBeforeDismiss, onDismissAttempt,
        presented, onDismissed, modifier, background, dismissGuard, stepContent,
    )
}
