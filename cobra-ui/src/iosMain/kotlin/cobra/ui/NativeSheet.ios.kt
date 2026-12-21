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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIAction
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem.UIBarButtonSystemItemClose
import platform.UIKit.UINavigationController
import platform.UIKit.UIPresentationController
import platform.UIKit.UIRectEdgeNone
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIViewController
import platform.UIKit.accessibilityLabel
import platform.UIKit.modalInPresentation
import platform.UIKit.navigationItem
import platform.UIKit.presentationController
import platform.UIKit.sheetPresentationController
import platform.darwin.NSObject


private val GrabberInset = 20.dp
private const val PRESENT_RETRY_FRAMES = 120

@OptIn(ExperimentalForeignApi::class)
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
    val currentOnDismissRequest = rememberUpdatedState(onDismissRequest)
    val currentEnvironment = rememberUpdatedState(environment)
    val hostController = LocalUIViewController.current
    val hostedContent = remember { mutableStateOf<@Composable () -> Unit>({}) }
    SideEffect { hostedContent.value = content }
    val presenter = remember(hostController, dismissButtonTitle) {
        IosSheetPresenter(
            host = hostController,
            dismissButtonTitle = dismissButtonTitle,
            onDismissedByUser = { currentOnDismissRequest.value() },
            controllerFactory = {
                createSheetContentController(currentEnvironment, hostedContent, dismissButtonTitle != null)
            },
        )
    }
    DisposableEffect(presenter) { onDispose { presenter.dispose() } }
    // A replaced host needs a fresh presentation and guard, even with an unchanged detent.
    LaunchedEffect(presenter, detent) {
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = PRESENT_RETRY_FRAMES),
            present = { presenter.present(detent) },
            awaitFrame = { withFrameNanos { } },
            onGaveUp = { currentOnDismissRequest.value() },
        )
    }
    LaunchedEffect(presenter, dismissGuarded) { presenter.setGuarded(dismissGuarded) }
}

internal fun createSheetContentController(
    environment: State<NativePresentationEnvironment>,
    content: State<@Composable () -> Unit>,
    hasDismissButton: Boolean = false,
): UIViewController = ComposeUIViewController {
    CompositionLocalProvider(LocalNativeSheetDismissButton provides hasDismissButton) {
        SheetHost(environment) { content.value() }
    }
}

/** Only caller theme and feature owners cross; focus/window/input belong to this root. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SheetHost(
    environment: State<NativePresentationEnvironment>,
    topInset: Dp = GrabberInset,
    insetSides: WindowInsetsSides = WindowInsetsSides.Horizontal,
    content: @Composable () -> Unit,
) {
    val current = environment.value
    current.themedRoot {
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides current.viewModelStoreOwner,
            LocalLifecycleOwner provides current.lifecycleOwner,
        ) {
            Surface(Modifier.fillMaxSize(), color = BottomSheetDefaults.ContainerColor) {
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
    private val presentationHost: IosPresentationHost = IosPresentationHost(host),
) : NSObject(), UIAdaptivePresentationControllerDelegateProtocol {

    private var presented: UIViewController? = null
    private var guarded: Boolean = false
    private var dismissButton: UIBarButtonItem? = null
    private var dismissalRequested = false

    /**
     * True once this presenter owns a presented controller. Returns false while UIKit cannot accept
     * the presentation — something else is still animating away — so the caller can retry rather
     * than believe a sheet is up that never appeared.
     */
    fun present(detent: NativeSheetDetent): Boolean {
        val existing = presented
        if (existing != null) {
            applyDetent(existing, detent)
        } else {
            val target = presentationHost.topMostPresentableController() ?: return false
            val content = controllerFactory()
            val controller = if (dismissButtonTitle == null) content else {
                content.edgesForExtendedLayout = UIRectEdgeNone
                UINavigationController(rootViewController = content).also { navigation ->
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
            dismissalRequested = false
            applyDetent(controller, detent)
            controller.modalInPresentation = guarded
            controller.presentationController?.delegate = this
            // Owned from creation, not from the presentation completing: a dispose that lands mid-
            // animation must still be able to take this controller away, or it is orphaned on screen.
            presented = controller
            target.presentViewController(controller, animated = true, completion = null)
        }
        return true
    }

    fun dismiss() {
        val controller = presented ?: return
        presented = null
        dismissButton?.enabled = false
        dismissButton?.primaryAction = null
        dismissButton = null
        // Release the gesture guard first: `modalInPresentation` only blocks the USER's swipe, but a
        // guarded controller left behind by a failed programmatic dismissal would be one the user
        // cannot close either.
        controller.modalInPresentation = false
        controller.dismissViewControllerAnimated(true, completion = null)
    }

    fun setGuarded(value: Boolean) {
        guarded = value
        presented?.modalInPresentation = value
        dismissButton?.enabled = !value && !dismissalRequested
    }

    private fun requestDismissal(controller: UIViewController) {
        if (presented !== controller || guarded || dismissalRequested) return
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
        val controller = presented ?: return
        if (presentationController.presentedViewController != controller) return
        presented = null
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
    content: @Composable () -> Unit,
) {
    NativeSheet(onDismissRequest, environment, detent, dismissGuarded || holdDetent, modifier, dismissButtonTitle, content)
}
