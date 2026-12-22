package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIAction
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem.UIBarButtonSystemItemClose
import platform.UIKit.UIColor
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UINavigationController
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIPresentationController
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIViewController
import platform.UIKit.accessibilityLabel
import platform.UIKit.modalInPresentation
import platform.UIKit.navigationItem
import platform.UIKit.presentationController
import platform.UIKit.sheetPresentationController
import platform.UIKit.transitionCoordinator
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.objc.sel_registerName
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

/** The UIKit transitions a step flow depends on, injectable so a test can hold their completions. */
internal interface IosStepPresentationDriver {
    fun present(target: UIViewController, controller: UIViewController, completion: () -> Unit)

    fun dismiss(controller: UIViewController, completion: () -> Unit)

    /**
     * True while the stack is in a transition, whether UIKit animates it or the user drags it;
     * [action] then runs once it has ended. UIKit applies a change made during one late, which would
     * read back as a user's pop.
     */
    fun afterTransition(navigation: UINavigationController, action: () -> Unit): Boolean
}

@OptIn(ExperimentalForeignApi::class)
internal object UIKitStepPresentationDriver : IosStepPresentationDriver {
    override fun present(target: UIViewController, controller: UIViewController, completion: () -> Unit) {
        target.presentViewController(controller, animated = true, completion = completion)
    }

    override fun dismiss(controller: UIViewController, completion: () -> Unit) {
        val presenting = controller.presentingViewController
        if (presenting == null) {
            completion()
            return
        }
        val child = controller.presentedViewController
        val childTransition = child?.takeIf { it.isBeingDismissed() }?.transitionCoordinator
        if (childTransition != null) {
            // UIKit drops a dismissal asked for while a child, such as an alert, is still leaving.
            childTransition.animateAlongsideTransition(null) { _ ->
                dispatch_async(dispatch_get_main_queue()) { dismiss(controller, completion) }
            }
            return
        }
        // Asked of a controller that presents another, a dismissal removes only that other one.
        val owner = if (child != null) presenting else controller
        owner.dismissViewControllerAnimated(true, completion = completion)
    }

    override fun afterTransition(navigation: UINavigationController, action: () -> Unit): Boolean {
        val transition = navigation.transitionCoordinator ?: return false
        return transition.animateAlongsideTransition(null) { _ ->
            dispatch_async(dispatch_get_main_queue()) { action() }
        }
    }
}

private const val STEP_PRESENT_ACCEPTANCE_GRACE_FRAMES = 60

/** What the caller currently asks of a step flow; one value per committed composition. */
internal data class IosStepSheetState(
    val steps: List<Any>,
    val titles: List<String?>,
    val dismissButtonTitle: String?,
    val presentation: NativeStepPresentation,
    val popGestureEnabled: Boolean = true,
    val dismissGuarded: Boolean = false,
    val confirmBeforeDismiss: Boolean = false,
    val presented: Boolean = true,
    val background: NativeSheetBackground = NativeSheetBackground.Opaque,
) {
    val usesTransparentSheet: Boolean
        get() = background == NativeSheetBackground.SystemMaterial && presentation is NativeStepPresentation.Sheet
}

internal class IosStepSheetCallbacks(
    val onBackRequested: () -> Unit,
    val onDismissRequest: () -> NativeDismissResult,
    val onDismissAttempt: () -> Unit,
    val onDismissed: () -> Unit,
    /** A presentation is wanted: [IosStepSheetPresenter.present] should be attempted until it succeeds. */
    val onPresentationNeeded: () -> Unit,
    /** A swipe popped a step: [IosStepSheetPresenter.settlePop] is due once the caller has answered. */
    val onSettleNeeded: () -> Unit,
    /** Live dismissal guard consulted at swipe, close, and Back admission. */
    val isDismissGuarded: () -> Boolean = { false },
)

/**
 * Mirrors a caller-owned stack onto one presented [UINavigationController].
 *
 * Each presentation is its own object, and every UIKit callback and completion checks that it still
 * is the current one, so a disposed, replaced or superseded presentation reports nothing.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
internal class IosStepSheetPresenter(
    private val presentationHost: IosPresentationHost,
    private val controllerFactory: (Any, Boolean) -> UIViewController,
    private val callbacks: IosStepSheetCallbacks,
    private val driver: IosStepPresentationDriver = UIKitStepPresentationDriver,
    private val useLegacyMaterial: () -> Boolean = { !isIos26OrLater() },
) : NSObject(), UINavigationControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {

    private class Step(val value: Any, val controller: UIViewController)

    private class Presentation(
        val navigation: UINavigationController,
        val fullScreen: Boolean,
        val transparent: Boolean,
    ) {
        /** The stack as last mirrored onto [navigation]. */
        var stack: List<Step> = emptyList()

        /** Steps a swipe removed, kept so that a restore brings back the same controllers. */
        var swipedAway: List<Step> = emptyList()
        var close: UIBarButtonItem? = null
        var appeared = false
        var dismissing = false
        var closeAccepted = false
        var awaitingPop = false
        var gone = false
    }

    private var state: IosStepSheetState? = null
    private var current: Presentation? = null
    private var pendingSheet: Presentation? = null
    private var pendingGraceFrames: Int = 0

    /** A superseded presentation that has not yet left the screen. */
    private var departing: Presentation? = null

    /**
     * Presentations given up before UIKit took them; it may still show one late. The completion UIKit
     * holds keeps each alive, so one it has let go of disappears by itself.
     */
    private val dropped = mutableListOf<WeakReference<Presentation>>()
    private var requested = false

    /** The user, or an exhausted retry, ended this request; an unchanged one must not reopen it. */
    private var spent = false
    private var disposed = false

    fun update(next: IosStepSheetState) {
        require(next.steps.isNotEmpty()) { "A step flow needs at least its root step" }
        if (disposed) return
        val previous = state
        state = next
        if (!next.presented) spent = false
        val sheet = current
        when {
            sheet == null -> requestPresentation()
            sheet.dismissing -> Unit
            !next.presented -> beginDismissal(sheet)
            (next.presentation == NativeStepPresentation.FullScreen) != sheet.fullScreen -> supersede(sheet)
            next.usesTransparentSheet != sheet.transparent -> supersede(sheet)
            else -> {
                if (sheet.awaitingPop && next.steps == sheet.stack.map { it.value }) endSwipe(sheet)
                if (previous?.presentation != next.presentation) applyDetent(sheet, next.presentation)
                reconcile(sheet, animated = true)
            }
        }
    }

    /** False once the caller has withdrawn its request, which [present] then reports without the host. */
    fun isWanted(): Boolean = state?.presented == true

    /** False only while UIKit cannot accept or has not yet confirmed a wanted presentation. */
    fun present(): Boolean {
        val request = state
        if (disposed) return true
        if (departing != null) return false
        pendingSheet?.let { awaiting ->
            if (awaiting !== current || awaiting.dismissing) {
                pendingSheet = null
            } else if (isTaken(awaiting)) {
                pendingSheet = null
                return true
            } else if (pendingGraceFrames > 0) {
                pendingGraceFrames--
                return false
            } else {
                // UIKit silently declined this attempt; retire it locally and allow a retry.
                drop(awaiting)
                requested = true
                return false
            }
        }
        if (current != null) return true
        if (!requested || request == null) return true
        if (!request.presented) {
            // Withdrawn before anything reached the screen; the caller still waits for its completion.
            requested = false
            callbacks.onDismissed()
            return true
        }
        dropped.mapNotNull { it.get() }.firstOrNull { presentationHost.hasTaken(it.navigation) }?.let { late ->
            // UIKit took it after all. Its dismissal would also remove a sheet presented over it.
            late.gone = false
            departing = late
            return false
        }
        val target = presentationHost.topMostPresentableController() ?: return false
        requested = false
        val sheet = createPresentation(request)
        current = sheet
        pendingSheet = sheet
        pendingGraceFrames = STEP_PRESENT_ACCEPTANCE_GRACE_FRAMES
        refresh(sheet)
        driver.present(target, sheet.navigation) { arrived(sheet) }
        if (isTaken(sheet)) {
            if (pendingSheet === sheet) pendingSheet = null
            return true
        }
        return false
    }

    /** The host never accepted the presentation, so the flow ends as a user dismissal would. */
    fun presentationGaveUp() {
        if (disposed || departing != null) return
        val unaccepted = pendingSheet
        if (!requested && unaccepted == null) return
        requested = false
        if (unaccepted != null) drop(unaccepted)
        spent = true
        if (state?.presented == true) callbacks.onDismissRequest()
        callbacks.onDismissed()
    }

    /** Restores a swiped-away step that the caller has not removed from its own stack. */
    fun settlePop() {
        val sheet = current ?: return
        if (!sheet.awaitingPop) return
        sheet.awaitingPop = false
        reconcile(sheet, animated = false)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        requested = false
        pendingSheet = null
        current?.let { sheet ->
            current = null
            retire(sheet)
        }
    }

    override fun navigationController(
        navigationController: UINavigationController,
        didShowViewController: UIViewController,
        animated: Boolean,
    ) {
        val sheet = current ?: return
        if (navigationController != sheet.navigation) return
        absorbSwipe(sheet)
        refresh(sheet)
    }

    /** UIKit dismissed the sheet itself, which the caller cannot have seen. */
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
        val sheet = current ?: return
        if (presentationController.presentedViewController != sheet.navigation) return
        current = null
        if (pendingSheet === sheet) pendingSheet = null
        spent = true
        release(sheet)
        if (!sheet.closeAccepted) callbacks.onDismissRequest()
        callbacks.onDismissed()
    }

    override fun presentationControllerShouldDismiss(presentationController: UIPresentationController): Boolean {
        val sheet = current ?: return true
        val request = state ?: return true
        if (presentationController.presentedViewController != sheet.navigation) return true
        if (sheet.fullScreen || sheet.dismissing) return true
        if (isGuarded(request)) return false
        return !request.confirmBeforeDismiss || sheet.closeAccepted
    }

    override fun presentationControllerDidAttemptToDismiss(presentationController: UIPresentationController) {
        val sheet = current ?: return
        val request = state ?: return
        if (presentationController.presentedViewController != sheet.navigation) return
        if (sheet.fullScreen || sheet.dismissing || sheet.closeAccepted) return
        if (request.confirmBeforeDismiss && !isGuarded(request)) callbacks.onDismissAttempt()
    }

    private fun isGuarded(request: IosStepSheetState): Boolean =
        request.dismissGuarded || callbacks.isDismissGuarded()

    private fun requestPresentation() {
        val request = state ?: return
        if (disposed || current != null || !request.presented || spent || requested) return
        requested = true
        callbacks.onPresentationNeeded()
    }

    private fun createPresentation(request: IosStepSheetState): Presentation {
        val navigation = UINavigationController(nibName = null, bundle = null)
        val fullScreen = request.presentation == NativeStepPresentation.FullScreen
        val transparent = request.usesTransparentSheet
        if (fullScreen) navigation.modalPresentationStyle = UIModalPresentationFullScreen
        if (transparent) {
            navigation.view.backgroundColor = UIColor.clearColor
            navigation.view.opaque = false
        }
        navigation.loadViewIfNeeded()
        if (transparent) {
            configureTransparentSheetController(navigation, installLegacyMaterial = useLegacyMaterial())
        }
        val sheet = Presentation(navigation, fullScreen, transparent)
        sheet.stack = request.steps.map { Step(it, controllerFactory(it, transparent)) }
        applyChrome(sheet, request)
        navigation.setViewControllers(sheet.stack.map { it.controller }, animated = false)
        navigation.delegate = this
        applyDetent(sheet, request.presentation)
        navigation.presentationController?.delegate = this
        return sheet
    }

    private fun applyDetent(sheet: Presentation, presentation: NativeStepPresentation) {
        if (presentation !is NativeStepPresentation.Sheet) return
        sheet.navigation.sheetPresentationController?.apply {
            detents = listOf(
                when (presentation.detent) {
                    NativeSheetDetent.Medium -> UISheetPresentationControllerDetent.mediumDetent()
                    NativeSheetDetent.Large -> UISheetPresentationControllerDetent.largeDetent()
                },
            )
            prefersGrabberVisible = true
        }
    }

    private fun arrived(sheet: Presentation) {
        sheet.appeared = true
        if (pendingSheet === sheet) pendingSheet = null
        // A dismissal asked for during the animation, or a retirement, waits until here.
        if (sheet !== current || sheet.dismissing) startDismissal(sheet)
    }

    /** False while UIKit has neither shown nor accepted [sheet], so its completion may never come. */
    private fun isTaken(sheet: Presentation): Boolean =
        sheet.appeared || presentationHost.hasTaken(sheet.navigation)

    private fun beginDismissal(sheet: Presentation) {
        if (!isTaken(sheet)) {
            drop(sheet)
            callbacks.onDismissed()
            return
        }
        sheet.dismissing = true
        if (pendingSheet === sheet) pendingSheet = null
        refresh(sheet)
        if (sheet.appeared) startDismissal(sheet)
    }

    private fun supersede(sheet: Presentation) {
        spent = false
        requested = true
        if (isTaken(sheet)) {
            current = null
            if (pendingSheet === sheet) pendingSheet = null
            departing = sheet
            retire(sheet)
        } else {
            drop(sheet)
        }
        callbacks.onPresentationNeeded()
    }

    /** Forgets a presentation UIKit has not taken; [arrived] still takes it away if it comes late. */
    private fun drop(sheet: Presentation) {
        current = null
        if (pendingSheet === sheet) pendingSheet = null
        retire(sheet)
        release(sheet)
        dropped.removeAll { it.get() == null }
        dropped += WeakReference(sheet)
    }

    /** Takes a presentation away without any further report from it. */
    private fun retire(sheet: Presentation) {
        sheet.close?.enabled = false
        sheet.navigation.modalInPresentation = false
        if (sheet.appeared && !sheet.dismissing) startDismissal(sheet)
    }

    private fun startDismissal(sheet: Presentation) {
        driver.dismiss(sheet.navigation) { left(sheet) }
    }

    private fun left(sheet: Presentation) {
        if (sheet.gone) return
        release(sheet)
        when {
            disposed -> Unit
            departing === sheet -> {
                departing = null
                // A fresh retry budget: the wait for the old sheet is not a refusal by the host.
                if (requested) callbacks.onPresentationNeeded()
            }
            current === sheet -> {
                current = null
                callbacks.onDismissed()
                requestPresentation()
            }
        }
    }

    /** Breaks the references from UIKit back to this presenter once a presentation has left. */
    private fun release(sheet: Presentation) {
        sheet.gone = true
        sheet.close?.primaryAction = null
        (sheet.stack + sheet.swipedAway).forEach { it.controller.navigationItem.backAction = null }
        sheet.navigation.delegate = null
    }

    private fun reconcile(sheet: Presentation, animated: Boolean) {
        if (sheet !== current || sheet.dismissing) return
        if (driver.afterTransition(sheet.navigation) { reconcile(sheet, animated) }) {
            // The flags apply at once; only the stack waits for the transition to end.
            refresh(sheet)
            return
        }
        absorbSwipe(sheet)
        if (sheet.awaitingPop) {
            refresh(sheet)
            return
        }
        val request = state ?: return
        val operation = nativeStepOperation(sheet.stack.map { it.value }, request.steps)
        val available = (sheet.stack + sheet.swipedAway).toMutableList()
        // An equal step keeps its controller, preferably the one already at the same depth.
        val kept = request.steps.mapIndexed { index, value ->
            sheet.stack.getOrNull(index)?.takeIf { it.value == value && available.remove(it) }
        }
        sheet.stack = request.steps.mapIndexed { index, value ->
            kept[index]
                ?: available.firstOrNull { it.value == value }?.also { available.remove(it) }
                ?: Step(value, controllerFactory(value, sheet.transparent))
        }
        sheet.swipedAway = emptyList()
        applyChrome(sheet, request)
        val controllers = sheet.stack.map { it.controller }
        // Off screen UIKit applies an animated change late, so only a visible stack animates.
        val animate = animated && sheet.navigation.viewIfLoaded?.window != null
        // The record is updated first, so that none of these reads back as a user's pop.
        when (operation) {
            NativeStepOperation.Keep -> Unit
            NativeStepOperation.Push -> sheet.navigation.pushViewController(controllers.last(), animate)
            is NativeStepOperation.PopTo -> sheet.navigation.popToViewController(controllers.last(), animate)
            is NativeStepOperation.SetStack ->
                sheet.navigation.setViewControllers(controllers, animate && operation.animated)
        }
        refresh(sheet)
    }

    /** UIKit has already removed a step the record still holds: only an interactive pop does that. */
    private fun absorbSwipe(sheet: Presentation) {
        if (sheet.dismissing) return
        val shown = sheet.navigation.viewControllers
        if (shown.isEmpty() || shown.size >= sheet.stack.size) return
        if (shown != sheet.stack.take(shown.size).map { it.controller }) return
        sheet.swipedAway = sheet.stack.drop(shown.size) + sheet.swipedAway
        sheet.stack = sheet.stack.take(shown.size)
        if (state?.let(::isGuarded) == true) {
            reconcile(sheet, animated = false)
            return
        }
        sheet.awaitingPop = true
        callbacks.onSettleNeeded()
        callbacks.onBackRequested()
    }

    private fun endSwipe(sheet: Presentation) {
        sheet.awaitingPop = false
        sheet.swipedAway = emptyList()
    }

    private fun applyChrome(sheet: Presentation, request: IosStepSheetState) {
        sheet.stack.forEachIndexed { index, step ->
            val item = step.controller.navigationItem
            item.title = request.titles.getOrNull(index)
            if (index == 0) {
                item.backAction = null
                item.leftBarButtonItem = closeItem(sheet, request.dismissButtonTitle)
            } else {
                item.leftBarButtonItem = null
                if (item.backAction == null) {
                    item.backAction = UIAction.actionWithHandler { requestBack(sheet) }
                }
            }
        }
    }

    private fun closeItem(sheet: Presentation, title: String?): UIBarButtonItem? {
        if (title == null) return null
        val item = sheet.close ?: UIBarButtonItem(
            barButtonSystemItem = UIBarButtonSystemItemClose,
            primaryAction = UIAction.actionWithTitle(title, null, null) { requestClose(sheet) },
        ).also { sheet.close = it }
        item.accessibilityLabel = title
        return item
    }

    private fun requestClose(sheet: Presentation) {
        val request = state ?: return
        if (sheet !== current || sheet.dismissing || sheet.closeAccepted || isGuarded(request)) return
        sheet.closeAccepted = true
        refresh(sheet)
        if (callbacks.onDismissRequest() == NativeDismissResult.Refused) {
            sheet.closeAccepted = false
            refresh(sheet)
        }
    }

    private fun requestBack(sheet: Presentation) {
        val request = state ?: return
        if (sheet !== current || sheet.dismissing || sheet.awaitingPop || isGuarded(request)) return
        callbacks.onBackRequested()
    }

    /** Applies the caller's flags to the open presentation. */
    private fun refresh(sheet: Presentation) {
        val request = state ?: return
        val live = sheet === current && !sheet.dismissing
        sheet.close?.enabled = live && !request.dismissGuarded && !sheet.closeAccepted
        sheet.navigation.modalInPresentation = live && (request.dismissGuarded || request.confirmBeforeDismiss)
        val canSwipeBack = live && sheet.stack.size > 1 && request.popGestureEnabled && !request.dismissGuarded
        sheet.navigation.interactivePopGestureRecognizer?.enabled = canSwipeBack
        contentPopGesture(sheet.navigation)?.enabled = canSwipeBack
    }

    /** iOS 26 can also pop from a drag across the content; the platform bindings do not declare it. */
    private fun contentPopGesture(navigation: UINavigationController): UIGestureRecognizer? {
        val getter = sel_registerName("interactiveContentPopGestureRecognizer")
        if (!navigation.respondsToSelector(getter)) return null
        return navigation.performSelector(getter) as? UIGestureRecognizer
    }
}
