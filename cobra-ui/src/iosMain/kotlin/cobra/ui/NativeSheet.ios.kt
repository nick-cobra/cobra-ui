package cobra.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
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
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.UIVisualEffectView
import platform.UIKit.accessibilityLabel
import platform.UIKit.modalInPresentation
import platform.UIKit.navigationController
import platform.UIKit.navigationItem
import platform.UIKit.presentationController
import platform.UIKit.sheetPresentationController
import platform.darwin.NSObject


private val GrabberInset = 20.dp
private const val PRESENT_RETRY_FRAMES = 120
private const val PRESENT_ACCEPTANCE_GRACE_FRAMES = 60
private const val CLOSE_SETTLE_FRAMES = 2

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
    IosNativeSheet(onDismissRequest, environment, detent, minimum = null, dismissGuarded, dismissButtonTitle, background, content = content)
}

/** Asks for the height of the sheet again after every change of the size or the safe areas of the window. */
@Composable
private fun AskForHeightWhenTheWindowChanges(presenter: IosSheetPresenter) {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val left = safe.getLeft(density, direction)
    val right = safe.getRight(density, direction)
    val bottom = safe.getBottom(density)
    LaunchedEffect(presenter, size, left, right, bottom) { presenter.askForHeightAgain() }
}

/** [minimum] counts for [NativeSheetDetent.Medium] only. [contentHeight] takes the place of [detent], and a caller always gives it or never. */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun IosNativeSheet(
    onDismissRequest: () -> Unit,
    environment: NativePresentationEnvironment,
    detent: NativeSheetDetent,
    minimum: HalfHeightMinimum?,
    dismissGuarded: Boolean = false,
    dismissButtonTitle: String? = null,
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
    contentHeight: NativeSheetContentHeight? = null,
    content: @Composable () -> Unit,
) {
    val currentOnDismissRequest = rememberUpdatedState(onDismissRequest)
    val currentEnvironment = rememberUpdatedState(environment)
    val currentTitle = rememberUpdatedState(dismissButtonTitle)
    val hostController = LocalUIViewController.current
    val hostedContent = remember { mutableStateOf<@Composable () -> Unit>({}) }
    SideEffect { hostedContent.value = content }
    val chrome = IosSheetChrome(
        hasDismissButton = dismissButtonTitle != null,
        transparent = background == NativeSheetBackground.SystemMaterial,
    )
    // A caller that accepts Close removes this call, and with it the wait.
    val closeWaits = rememberCoroutineScope()
    val presenter = remember(hostController) {
        IosSheetPresenter(
            host = hostController,
            onDismissedByUser = { currentOnDismissRequest.value() },
            awaitCloseAnswer = { onKept ->
                // At once, so that the next frame counts. A wait that began with a composition would miss it.
                closeWaits.launch(start = CoroutineStart.UNDISPATCHED) {
                    repeat(CLOSE_SETTLE_FRAMES) { withFrameNanos { } }
                    onKept()
                }
            },
            controllerFactory = { current ->
                createSheetContentController(
                    environment = currentEnvironment,
                    content = hostedContent,
                    hasDismissButton = current.hasDismissButton,
                    transparent = current.transparent,
                    fitsContent = contentHeight != null,
                )
            },
        )
    }
    DisposableEffect(presenter) { onDispose { presenter.dispose() } }
    SideEffect { presenter.setDismissButtonTitle(dismissButtonTitle) }
    if (minimum != null) AskForHeightWhenTheWindowChanges(presenter)
    // A replaced host needs a fresh presentation and guard, even with an unchanged detent. A sheet that
    // left with one below it needs to be asked for again, with every retry.
    LaunchedEffect(presenter, detent, minimum, contentHeight, chrome, presenter.timesLost) {
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = PRESENT_RETRY_FRAMES),
            present = {
                // Compose can run this before the SideEffect above, and a new sheet needs its name.
                presenter.setDismissButtonTitle(currentTitle.value)
                presenter.present(detent, chrome, minimum, contentHeight)
            },
            awaitFrame = { presenter.presentationHost.awaitRetryFrame(presenter::isTaken) },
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
    fitsContent: Boolean = false,
): UIViewController = ComposeUIViewController(
    configure = { showSheetContent(transparent) },
) {
    CompositionLocalProvider(LocalNativeSheetDismissButton provides hasDismissButton, LocalSheetFitsContent provides fitsContent) {
        SheetHost(environment, transparent = transparent) { content.value() }
    }
}.also { controller ->
    if (transparent) {
        controller.view.backgroundColor = UIColor.clearColor
        controller.view.opaque = false
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun createSheetGround(): UIView = UIView().apply {
    autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
    userInteractionEnabled = false
}

/** Only caller theme and feature owners cross; focus/window/input belong to this root. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalForeignApi::class)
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
            val color = if (transparent) Color.Transparent else BottomSheetDefaults.ContainerColor
            val controller = LocalUIViewController.current
            val hasBar = LocalNativeSheetDismissButton.current
            // Compose leaves a hole in its drawing for a UIKitView beneath it, such as a picker. This shows there.
            // Compose makes the background of its own view white or black again whenever the traits change, for
            // example when the phone is turned or folded. So the colour is on a view of its own, behind all others.
            val ground = remember(controller) { createSheetGround() }
            DisposableEffect(ground, transparent) {
                if (!transparent) {
                    ground.setFrame(controller.view.bounds)
                    controller.view.insertSubview(ground, atIndex = 0)
                }
                onDispose { ground.removeFromSuperview() }
            }
            SideEffect {
                if (!transparent) {
                    ground.backgroundColor = color.toUIColor()
                    // This root begins below the bar with Close, and there the navigation controller's view shows.
                    if (hasBar) controller.navigationController?.view?.backgroundColor = ground.backgroundColor
                }
            }
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = color,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                val room = Modifier.fillMaxSize()
                    // Consume this root's chrome and keyboard without adding screen-wide
                    // vertical system-bar insets to the existing grabber spacing.
                    .windowInsetsPadding(sheetHorizontalInsets())
                    .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                val around = WindowInsets.safeDrawing.only(insetSides).only(WindowInsetsSides.Vertical)
                if (LocalSheetFitsContent.current) {
                    // Compose counts the status bar of the screen too, which is higher than the bar of a sheet before iOS 26.
                    val bar = sheetTopInsets().only(insetSides)
                    SheetFitLayout(topInset, room.windowInsetsPadding(bar).consumeWindowInsets(around), content)
                } else {
                    Box(room.windowInsetsPadding(around).imePadding().padding(top = topInset)) { content() }
                }
            }
        }
    }
}

/** What a sheet can change only with a new controller. The text of the title is not part of it. */
internal data class IosSheetChrome(val hasDismissButton: Boolean = false, val transparent: Boolean = false)

@OptIn(ExperimentalForeignApi::class)
internal class IosSheetPresenter(
    private val host: UIViewController,
    private val onDismissedByUser: () -> Unit,
    private val controllerFactory: (IosSheetChrome) -> UIViewController,
    private var dismissButtonTitle: String? = null,
    transparent: Boolean = false,
    val presentationHost: IosPresentationHost = IosPresentationHost(host),
    private val presentController: (
        target: UIViewController,
        controller: UIViewController,
        onPresented: () -> Unit,
    ) -> Unit = { target, controller, onPresented ->
        target.presentViewController(controller, animated = true, completion = onPresented)
    },
    private val useLegacyMaterial: () -> Boolean = { !isIos26OrLater() },
    /** Runs `onKept` once the caller has had time to answer a tap on Close, unless it takes the sheet away. */
    private val awaitCloseAnswer: (onKept: () -> Unit) -> Unit = {},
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

    private var chrome = IosSheetChrome(hasDismissButton = dismissButtonTitle != null, transparent)
    private var presented: UIViewController? = null
    private var pending: PendingPresentation? = null

    /** A sheet with other chrome, until it has left. The next one takes its place. */
    private var replaced: UIViewController? = null

    /** A sheet that left the screen with one below it. The caller never closed it, so it returns as it was. */
    private var away: UIViewController? = null
    private var guarded: Boolean = false
    private var dismissButton: UIBarButtonItem? = null

    /** The tap on Close that the caller has yet to answer. It belongs to the newest sheet. */
    private var closeRequest: Any? = null

    init {
        presentationHost.onNoReturn = ::presentationGaveUp
    }

    /** How often a wanted sheet has left the screen with one below it. */
    var timesLost: Int by mutableIntStateOf(0)
        private set

    /**
     * True once UIKit has taken this presenter's controller, however long it then needs to show it.
     * Returns false while waiting on UIKit or while another transition blocks acceptance, so
     * [presentWithRetry] can keep polling and retry if UIKit declines.
     */
    fun present(
        detent: NativeSheetDetent,
        chrome: IosSheetChrome = this.chrome,
        minimum: HalfHeightMinimum? = null,
        contentHeight: NativeSheetContentHeight? = null,
    ): Boolean = attempt(detent, chrome, minimum, contentHeight).also { if (it) presentationHost.endTurn() }

    private fun attempt(
        detent: NativeSheetDetent,
        wanted: IosSheetChrome,
        minimum: HalfHeightMinimum?,
        contentHeight: NativeSheetContentHeight?,
    ): Boolean {
        val pendingState = pendingPresentationState()
        if (pendingState == PendingPresentationState.Waiting) return false
        if (chrome != wanted) {
            chrome = wanted
            // Another change can come before the old sheet has left. The next one still takes its place.
            val old = presented
            if (old != null) {
                replaced = old
                presentationHost.awaitTurn()
            }
            leave { if (replaced === old) replaced = null }
        }
        val existing = presented
        if (existing != null) {
            applyDetent(existing, detent, minimum, contentHeight)
            return true
        }
        val returning = away
        val target = presentationHost.controllerOnMyTurn(returning) ?: return false
        away = null
        returning?.let(presentationHost::release)
        val controller = returning ?: createController()
        sheetPresenters.addObject(this)
        applyDetent(controller, detent, minimum, contentHeight)
        controller.modalInPresentation = guarded
        controller.presentationController?.delegate = this
        // Tracked from creation, not from completion: a dispose that lands mid-animation must still
        // take this controller away, and an unaccepted attempt must retry after its grace window.
        pending = PendingPresentation(controller)
        presentController(target, controller) {
            pending?.takeIf { it.controller === controller }?.accepted = true
        }
        if (!presentationHost.hasTaken(controller)) {
            if (returning != null && pending?.accepted == false) keepAway(controller)
            return false
        }
        pending = null
        presented = controller
        replaced = null
        return true
    }

    /** UIKit has refused a sheet that was to return. The next attempt presents the same one. */
    private fun keepAway(controller: UIViewController) {
        pending = null
        away = controller
        presentationHost.keep(controller)
    }

    /** True once UIKit has taken a sheet that [present] has not reported yet. */
    fun isTaken(): Boolean = pending?.let { it.accepted || presentationHost.hasTaken(it.controller) } == true

    private fun createController(): UIViewController {
        val (hasDismissButton, transparent) = chrome
        val title = dismissButtonTitle.takeIf { hasDismissButton }
        val content = controllerFactory(chrome)
        val controller = if (title == null) content else {
            content.edgesForExtendedLayout = UIRectEdgeNone
            UINavigationController(rootViewController = content).also { navigation ->
                if (transparent) {
                    navigation.view.backgroundColor = UIColor.clearColor
                    navigation.view.opaque = false
                }
                val action = UIAction.actionWithTitle(title, null, null) {
                    requestDismissal(navigation)
                }
                dismissButton = UIBarButtonItem(
                    barButtonSystemItem = UIBarButtonSystemItemClose,
                    primaryAction = action,
                ).also { button ->
                    button.accessibilityLabel = title
                    button.enabled = !guarded
                    content.navigationItem.leftBarButtonItem = button
                }
            }
        }
        if (transparent) {
            configureTransparentSheetController(controller, installLegacyMaterial = useLegacyMaterial())
        }
        closeRequest = null
        return controller
    }

    /**
     * UIKit is about to take [controllers] away. A sheet whose own screen goes with them does not return.
     * Gives what is to run once they have gone, or null when it does not return.
     */
    fun leftWith(controllers: List<UIViewController>): (() -> Unit)? {
        val controller = presented ?: pending?.controller ?: return null
        if (controller !in controllers || presentationHost.isWithin(controllers)) return null
        presented = null
        pending = null
        // It was up, even if that has not been seen yet, and so has taken the place of another.
        replaced = null
        away = controller
        leavingControllers.addObject(controller)
        // Asked for only once UIKit has detached it, or its caller hears that it has closed: never both. Attempts that
        // start while UIKit still animates also make Compose draw, and iOS 18 then more often takes seconds to
        // complete the dismissal.
        return {
            if (away === controller) {
                presentationHost.keep(controller)
                onceGone(controller) { if (away === controller) timesLost++ }
            }
        }
    }

    /**
     * True when the sheet with changed chrome is to take the place of [controller], and still waits for that. It can
     * be up before the old one leaves, when its screen has moved to another window, and then has a place of its own.
     */
    fun replaces(controller: UIViewController): Boolean = replaced == controller && presentationHost in waitingHosts

    /** The retries ran out. A sheet that UIKit has confirmed by now stays; otherwise it ends as a user dismissal would. */
    fun presentationGaveUp() {
        presentationHost.endTurn()
        if (pendingPresentationState() == PendingPresentationState.Accepted) return
        if (away != null) dismiss()
        // Also after a tap on Close: the caller still has the sheet open, and must hear that it has gone.
        onDismissedByUser()
    }

    private fun pendingPresentationState(): PendingPresentationState {
        val attempt = pending ?: return PendingPresentationState.None
        return when {
            attempt.accepted || presentationHost.hasTaken(attempt.controller) -> {
                pending = null
                presented = attempt.controller
                replaced = null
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
        sheetPresenters.removeObject(this)
        presentationHost.endTurn()
        leave()
    }

    /** Takes the sheet away, if there is one. */
    private fun leave(onDismissed: () -> Unit = {}) {
        val returning = away
        val controller = returning ?: presented ?: pending?.controller ?: return
        away = null
        presented = null
        pending = null
        dismissButton?.enabled = false
        dismissButton?.primaryAction = null
        dismissButton = null
        // Release the gesture guard first: `modalInPresentation` only blocks the USER's swipe, but a
        // guarded controller left behind by a failed programmatic dismissal would be one the user
        // cannot close either.
        controller.modalInPresentation = false
        // One that is away is off the screen already, or leaves it with the one below.
        if (returning != null) presentationHost.release(returning) else dismissWithAllOver(controller, animated = true, onDismissed)
    }

    fun setGuarded(value: Boolean) {
        guarded = value
        (presented ?: pending?.controller ?: away)?.modalInPresentation = value
        dismissButton?.enabled = !value && closeRequest == null
    }

    /**
     * Names Close anew, on the open sheet or on the next one built. Null changes nothing: [IosSheetChrome.hasDismissButton]
     * decides whether there is a Close.
     */
    fun setDismissButtonTitle(value: String?) {
        if (value == null) return
        dismissButtonTitle = value
        dismissButton?.accessibilityLabel = value
    }

    /** The caller has kept the sheet after [request], so Close can ask again. Another tap or sheet waits for its own. */
    private fun settleClose(request: Any) {
        if (closeRequest !== request) return
        closeRequest = null
        dismissButton?.enabled = !guarded
    }

    private fun requestDismissal(controller: UIViewController) {
        val active = presented ?: pending?.controller ?: away
        if (active !== controller || guarded || closeRequest != null) return
        val request = Any()
        closeRequest = request
        dismissButton?.enabled = false
        awaitCloseAnswer { settleClose(request) }
        onDismissedByUser()
    }

    fun dispose() {
        // The sheet leaving composition must take the presented controller with it; otherwise a
        // navigation away leaves an orphaned sheet the host no longer believes is open.
        dismiss()
    }

    /** UIKit does this for a new size, but does not promise it for new safe areas alone. The sheet and its content stay. */
    fun askForHeightAgain() {
        presented?.sheetPresentationController?.invalidateDetents()
    }

    private fun applyDetent(
        controller: UIViewController,
        detent: NativeSheetDetent,
        minimum: HalfHeightMinimum?,
        contentHeight: NativeSheetContentHeight?,
    ) {
        controller.sheetPresentationController?.apply {
            detents = listOf(
                when {
                    contentHeight != null -> {
                        val content = (controller as? UINavigationController)?.topViewController ?: controller
                        SheetFitDetent().apply { root = content }.create()
                    }
                    detent == NativeSheetDetent.Large -> UISheetPresentationControllerDetent.largeDetent()
                    else ->
                        minimum?.let { halfHeightDetent(it) { host.viewIfLoaded?.window } } ?: UISheetPresentationControllerDetent.mediumDetent()
                },
            )
            prefersGrabberVisible = contentHeight?.showsGrabber ?: true
            // Otherwise UIKit gives it the whole screen of an iPhone on its side.
            prefersEdgeAttachedInCompactHeight = contentHeight != null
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
        onDismissedByUser()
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
    IosNativeSheet(
        onDismissRequest, environment, NativeSheetDetent.Large, minimum = null, dismissGuarded || holdDetent, dismissButtonTitle,
        background, contentHeight, content,
    )
}
