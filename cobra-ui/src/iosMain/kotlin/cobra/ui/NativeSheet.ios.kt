package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.uikit.ComposeUIViewControllerConfiguration
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIAction
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem.UIBarButtonSystemItemClose
import platform.UIKit.UIBlurEffect
import platform.UIKit.UIBlurEffectStyle
import platform.UIKit.UIColor
import platform.UIKit.UINavigationController
import platform.UIKit.UIPresentationController
import platform.UIKit.UIRectEdgeNone
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIVisualEffectView
import platform.UIKit.accessibilityLabel
import platform.UIKit.modalInPresentation
import platform.UIKit.navigationItem
import platform.UIKit.presentationController
import platform.UIKit.sheetPresentationController
import platform.darwin.NSObject


private val GrabberInset = 20.dp
private const val PRESENT_RETRY_FRAMES = 120
private const val PRESENT_ACCEPTANCE_GRACE_FRAMES = 60

@OptIn(ExperimentalForeignApi::class)
internal fun isIos26OrLater(): Boolean =
    NSProcessInfo.processInfo.operatingSystemVersion.useContents { majorVersion >= 26L }

@OptIn(ExperimentalForeignApi::class)
internal fun configureTransparentSheetController(controller: UIViewController, installLegacyMaterial: Boolean) {
    controller.view.backgroundColor = UIColor.clearColor
    controller.view.opaque = false
    if (installLegacyMaterial) {
        val blur = UIVisualEffectView(
            effect = UIBlurEffect.effectWithStyle(UIBlurEffectStyle.UIBlurEffectStyleSystemMaterial),
        ).apply {
            setFrame(controller.view.bounds)
            autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
            userInteractionEnabled = false
        }
        controller.view.insertSubview(blur, atIndex = 0)
    }
}

@OptIn(ExperimentalForeignApi::class)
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
    val currentOnDismissRequest = rememberUpdatedState(onDismissRequest)
    val currentEnvironment = rememberUpdatedState(environment)
    val hostController = LocalUIViewController.current
    val hostedContent = remember { mutableStateOf<@Composable () -> Unit>({}) }
    SideEffect { hostedContent.value = content }
    val transparent = background == NativeSheetBackground.SystemMaterial
    val presenter = remember(hostController, dismissButtonTitle, background) {
        IosSheetPresenter(
            host = hostController,
            dismissButtonTitle = dismissButtonTitle,
            transparent = transparent,
            onDismissedByUser = { currentOnDismissRequest.value() },
            controllerFactory = {
                createSheetContentController(
                    environment = currentEnvironment,
                    content = hostedContent,
                    hasDismissButton = dismissButtonTitle != null,
                    transparent = transparent,
                )
            },
        )
    }
    DisposableEffect(presenter) { onDispose { presenter.dispose() } }
    // A replaced host needs a fresh presentation and guard, even with an unchanged detent.
    LaunchedEffect(presenter, detent) {
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = PRESENT_RETRY_FRAMES),
            present = { presenter.present(detent) },
            awaitFrame = { presenter.presentationHost.awaitRetryFrame() },
            onGaveUp = presenter::presentationGaveUp,
        )
    }
    LaunchedEffect(presenter, dismissGuarded) { presenter.setGuarded(dismissGuarded) }
}

/** [SheetHost] ends at the keyboard. With Compose's default, the whole content could also move up out of the sheet. */
@OptIn(ExperimentalComposeUiApi::class)
internal fun ComposeUIViewControllerConfiguration.showSheetContent(transparent: Boolean) {
    opaque = !transparent
    onFocusBehavior = OnFocusBehavior.DoNothing
}

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
internal fun createSheetContentController(
    environment: State<NativePresentationEnvironment>,
    content: State<@Composable () -> Unit>,
    hasDismissButton: Boolean = false,
    transparent: Boolean = false,
): UIViewController = ComposeUIViewController(
    configure = { showSheetContent(transparent) },
) {
    CompositionLocalProvider(LocalNativeSheetDismissButton provides hasDismissButton) {
        SheetHost(environment, transparent = transparent) { content.value() }
    }
}.also { controller ->
    if (transparent) {
        controller.view.backgroundColor = UIColor.clearColor
        controller.view.opaque = false
    }
}

/** Only caller theme and feature owners cross; focus/window/input belong to this root. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SheetHost(
    environment: State<NativePresentationEnvironment>,
    topInset: Dp = GrabberInset,
    insetSides: WindowInsetsSides = WindowInsetsSides.Horizontal,
    transparent: Boolean = false,
    content: @Composable () -> Unit,
) {
    val current = environment.value
    val sheetBackground = if (transparent) NativeSheetBackground.SystemMaterial else NativeSheetBackground.Opaque
    current.themedRoot {
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides current.viewModelStoreOwner,
            LocalLifecycleOwner provides current.lifecycleOwner,
            LocalNativeSheetBackground provides sheetBackground,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = if (transparent) Color.Transparent else BottomSheetDefaults.ContainerColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(
                    Modifier.fillMaxSize()
                        // Consume this root's chrome and keyboard without adding screen-wide
                        // vertical system-bar insets to the existing grabber spacing.
                        .windowInsetsPadding(sheetHorizontalInsets())
                        .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides).only(WindowInsetsSides.Vertical))
                        .imePadding()
                        .padding(top = topInset),
                ) { content() }
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal class IosSheetPresenter(
    private val host: UIViewController,
    private val onDismissedByUser: () -> Unit,
    private val controllerFactory: () -> UIViewController,
    private val dismissButtonTitle: String? = null,
    private val transparent: Boolean = false,
    val presentationHost: IosPresentationHost = IosPresentationHost(host),
    private val presentController: (
        target: UIViewController,
        controller: UIViewController,
        onPresented: () -> Unit,
    ) -> Unit = { target, controller, onPresented ->
        target.presentViewController(controller, animated = true, completion = onPresented)
    },
    private val useLegacyMaterial: () -> Boolean = { !isIos26OrLater() },
) : NSObject(), UIAdaptivePresentationControllerDelegateProtocol {

    private data class PendingPresentation(
        val controller: UIViewController,
        var graceFramesRemaining: Int = PRESENT_ACCEPTANCE_GRACE_FRAMES,
        var accepted: Boolean = false,
    )

    private enum class PendingPresentationState {
        None,
        Waiting,
        Accepted,
    }

    private var presented: UIViewController? = null
    private var pending: PendingPresentation? = null
    private var guarded: Boolean = false
    private var dismissButton: UIBarButtonItem? = null
    private var dismissalRequested = false

    /**
     * True once UIKit has taken this presenter's controller, however long it then needs to show it.
     * Returns false while waiting on UIKit or while another transition blocks acceptance, so
     * [presentWithRetry] can keep polling and retry if UIKit declines.
     */
    fun present(detent: NativeSheetDetent): Boolean {
        val pendingState = pendingPresentationState()
        if (pendingState == PendingPresentationState.Waiting) return false
        val existing = presented
        if (existing != null) {
            applyDetent(existing, detent)
            return true
        }
        val target = presentationHost.topMostPresentableController() ?: return false
        val content = controllerFactory()
        val controller = if (dismissButtonTitle == null) content else {
            content.edgesForExtendedLayout = UIRectEdgeNone
            UINavigationController(rootViewController = content).also { navigation ->
                if (transparent) {
                    navigation.view.backgroundColor = UIColor.clearColor
                    navigation.view.opaque = false
                }
                val action = UIAction.actionWithTitle(dismissButtonTitle, null, null) {
                    requestDismissal(navigation)
                }
                dismissButton = UIBarButtonItem(
                    barButtonSystemItem = UIBarButtonSystemItemClose,
                    primaryAction = action,
                ).also { button ->
                    button.accessibilityLabel = dismissButtonTitle
                    button.enabled = !guarded
                    content.navigationItem.leftBarButtonItem = button
                }
            }
        }
        if (transparent) {
            configureTransparentSheetController(controller, installLegacyMaterial = useLegacyMaterial())
        }
        dismissalRequested = false
        applyDetent(controller, detent)
        controller.modalInPresentation = guarded
        controller.presentationController?.delegate = this
        // Tracked from creation, not from completion: a dispose that lands mid-animation must still
        // take this controller away, and an unaccepted attempt must retry after its grace window.
        pending = PendingPresentation(controller)
        presentController(target, controller) {
            pending?.takeIf { it.controller === controller }?.accepted = true
        }
        if (!presentationHost.hasTaken(controller)) return false
        pending = null
        presented = controller
        return true
    }

    /** The retries ran out. A sheet that UIKit has confirmed by now stays; otherwise it ends as a user dismissal would. */
    fun presentationGaveUp() {
        if (pendingPresentationState() != PendingPresentationState.Accepted) onDismissedByUser()
    }

    private fun pendingPresentationState(): PendingPresentationState {
        val attempt = pending ?: return PendingPresentationState.None
        return when {
            attempt.accepted || presentationHost.hasTaken(attempt.controller) -> {
                pending = null
                presented = attempt.controller
                PendingPresentationState.Accepted
            }
            attempt.graceFramesRemaining > 0 -> {
                attempt.graceFramesRemaining--
                PendingPresentationState.Waiting
            }
            else -> {
                pending = null
                dismissButton?.enabled = false
                dismissButton?.primaryAction = null
                dismissButton = null
                PendingPresentationState.None
            }
        }
    }

    fun dismiss() {
        val controller = presented ?: pending?.controller ?: return
        presented = null
        pending = null
        dismissButton?.enabled = false
        dismissButton?.primaryAction = null
        dismissButton = null
        // Release the gesture guard first: `modalInPresentation` only blocks the USER's swipe, but a
        // guarded controller left behind by a failed programmatic dismissal would be one the user
        // cannot close either.
        controller.modalInPresentation = false
        dismissWithAllOver(controller, animated = true)
    }

    fun setGuarded(value: Boolean) {
        guarded = value
        (presented ?: pending?.controller)?.modalInPresentation = value
        dismissButton?.enabled = !value && !dismissalRequested
    }

    private fun requestDismissal(controller: UIViewController) {
        val active = presented ?: pending?.controller
        if (active !== controller || guarded || dismissalRequested) return
        dismissalRequested = true
        dismissButton?.enabled = false
        onDismissedByUser()
    }

    fun dispose() {
        // The sheet leaving composition must take the presented controller with it; otherwise a
        // navigation away leaves an orphaned sheet the host no longer believes is open.
        dismiss()
    }

    private fun applyDetent(controller: UIViewController, detent: NativeSheetDetent) {
        controller.sheetPresentationController?.apply {
            detents = listOf(
                when (detent) {
                    NativeSheetDetent.Medium -> UISheetPresentationControllerDetent.mediumDetent()
                    NativeSheetDetent.Large -> UISheetPresentationControllerDetent.largeDetent()
                },
            )
            prefersGrabberVisible = true
        }
    }

    /** Interactive dismissal — the one path Compose never sees, so it has to be reported back. */
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
        val controller = presented ?: pending?.controller ?: return
        if (presentationController.presentedViewController != controller) return
        presented = null
        pending = null
        dismissButton?.enabled = false
        dismissButton?.primaryAction = null
        dismissButton = null
        if (!dismissalRequested) onDismissedByUser()
    }
}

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
    NativeSheet(onDismissRequest, environment, detent, dismissGuarded || holdDetent, modifier, dismissButtonTitle, background, content)
}
