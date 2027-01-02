package cobra.ui

import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIColor
import platform.UIKit.UIViewController

private const val STEP_PRESENT_RETRY_FRAMES = 120

/** The frames a caller's recomposition needs to remove a swiped-away step before it is restored. */
private const val SWIPE_SETTLE_FRAMES = 2

public actual val nativeStepSheetHostsSteps: Boolean = true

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
    val hostController = LocalUIViewController.current
    IosNativeStepSheet(
        presentationHost = remember(hostController) { IosPresentationHost(hostController) },
        driver = UIKitStepPresentationDriver,
        controllerFactory = { liveEnvironment, liveContent ->
            { step, transparent -> createStepContentController(liveEnvironment, liveContent, step, transparent) }
        },
        steps = steps,
        onBackRequested = onBackRequested,
        popGestureEnabled = popGestureEnabled,
        stepTitle = stepTitle,
        onDismissRequest = onDismissRequest,
        dismissButtonTitle = dismissButtonTitle,
        environment = environment,
        presentation = presentation,
        dismissGuarded = dismissGuarded,
        confirmBeforeDismiss = confirmBeforeDismiss,
        onDismissAttempt = onDismissAttempt,
        presented = presented,
        onDismissed = onDismissed,
        background = background,
        dismissGuard = dismissGuard,
        stepContent = stepContent,
    )
}

/** The composition side of a step flow, with its UIKit host, transitions and step roots injectable. */
@Composable
internal fun <S : Any> IosNativeStepSheet(
    presentationHost: IosPresentationHost,
    driver: IosStepPresentationDriver,
    controllerFactory: (State<NativePresentationEnvironment>, State<@Composable (Any) -> Unit>) -> (Any, Boolean) -> UIViewController,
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
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
    dismissGuard: () -> Boolean = { false },
    contentHeight: NativeSheetContentHeight? = null,
    stepContent: @Composable (S) -> Unit,
) {
    require(steps.isNotEmpty()) { "A step flow needs at least its root step" }
    val currentOnBackRequested = rememberUpdatedState(onBackRequested)
    val currentOnDismissRequest = rememberUpdatedState(onDismissRequest)
    val currentOnDismissAttempt = rememberUpdatedState(onDismissAttempt)
    val currentOnDismissed = rememberUpdatedState(onDismissed)
    val currentDismissGuarded = rememberUpdatedState(dismissGuarded)
    val currentDismissGuard = rememberUpdatedState(dismissGuard)
    val currentEnvironment = rememberUpdatedState(environment)
    val latestStepContent = remember { mutableStateOf(stepContent) }
    SideEffect { latestStepContent.value = stepContent }
    // One stable renderer: each step root observes the caller's latest content through it.
    val hostedContent = remember {
        mutableStateOf<@Composable (Any) -> Unit>({ step ->
            @Suppress("UNCHECKED_CAST")
            latestStepContent.value(step as S)
        })
    }
    val presentationRequest = remember(presentationHost) { mutableIntStateOf(0) }
    val settleRequest = remember(presentationHost) { mutableIntStateOf(0) }
    val presenter = remember(presentationHost) {
        IosStepSheetPresenter(
            presentationHost = presentationHost,
            controllerFactory = controllerFactory(currentEnvironment, hostedContent),
            callbacks = IosStepSheetCallbacks(
                onBackRequested = { currentOnBackRequested.value() },
                onDismissRequest = { currentOnDismissRequest.value() },
                onDismissAttempt = { currentOnDismissAttempt.value() },
                onDismissed = { currentOnDismissed.value() },
                onPresentationNeeded = { presentationRequest.intValue++ },
                onSettleNeeded = { settleRequest.intValue++ },
                isDismissGuarded = { currentDismissGuarded.value || currentDismissGuard.value() },
            ),
            driver = driver,
        )
    }
    // Read in composition, so that a change to the caller's list or titles recomposes this call.
    val stack: List<S> = steps.toList()
    val state = IosStepSheetState(
        steps = stack,
        titles = stack.map(stepTitle),
        dismissButtonTitle = dismissButtonTitle,
        presentation = presentation,
        popGestureEnabled = popGestureEnabled,
        dismissGuarded = dismissGuarded,
        confirmBeforeDismiss = confirmBeforeDismiss,
        presented = presented,
        background = background,
        contentHeight = contentHeight,
    )
    DisposableEffect(presenter) { onDispose { presenter.dispose() } }
    SideEffect { presenter.update(state) }
    LaunchedEffect(presenter, presentationRequest.intValue) {
        if (presentationRequest.intValue > 0) {
            presentWithRetry(
                driver = SheetPresentationDriver(retryBudget = STEP_PRESENT_RETRY_FRAMES),
                present = presenter::present,
                awaitFrame = { presentationHost.awaitRetryFrame(presenter::isSettled) },
                onGaveUp = { presenter.presentationGaveUp() },
            )
        }
    }
    LaunchedEffect(presenter, settleRequest.intValue) {
        if (settleRequest.intValue > 0) {
            repeat(SWIPE_SETTLE_FRAMES) { withFrameNanos { } }
            presenter.settlePop()
        }
    }
}

/** Each step is its own Compose root, laid out below the bar that UIKit draws for it. */
@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
private fun createStepContentController(
    environment: State<NativePresentationEnvironment>,
    content: State<@Composable (Any) -> Unit>,
    step: Any,
    transparent: Boolean,
    fitsContent: Boolean = false,
): UIViewController = ComposeUIViewController(
    configure = { showSheetContent(transparent) },
) {
    CompositionLocalProvider(LocalNativeStepSheetChrome provides true, LocalSheetFitsContent provides fitsContent) {
        SheetHost(
            environment = environment,
            topInset = 0.dp,
            insetSides = WindowInsetsSides.Horizontal + WindowInsetsSides.Top,
            transparent = transparent,
        ) {
            content.value(step)
        }
    }
}.also { controller ->
    if (transparent) {
        controller.view.backgroundColor = UIColor.clearColor
        controller.view.opaque = false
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
    val hostController = LocalUIViewController.current
    IosNativeStepSheet(
        presentationHost = remember(hostController) { IosPresentationHost(hostController) },
        driver = UIKitStepPresentationDriver,
        controllerFactory = { liveEnvironment, liveContent ->
            { step, transparent -> createStepContentController(liveEnvironment, liveContent, step, transparent, fitsContent = true) }
        },
        steps = steps,
        onBackRequested = onBackRequested,
        popGestureEnabled = popGestureEnabled,
        stepTitle = stepTitle,
        onDismissRequest = onDismissRequest,
        dismissButtonTitle = dismissButtonTitle,
        environment = environment,
        presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large),
        dismissGuarded = dismissGuarded,
        confirmBeforeDismiss = confirmBeforeDismiss,
        onDismissAttempt = onDismissAttempt,
        presented = presented,
        onDismissed = onDismissed,
        background = background,
        dismissGuard = dismissGuard,
        contentHeight = contentHeight,
        stepContent = stepContent,
    )
}
