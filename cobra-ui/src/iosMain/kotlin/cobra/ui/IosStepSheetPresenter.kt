package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIAction
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem.UIBarButtonSystemItemClose
import platform.UIKit.UIColor
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIModalPresentationOverFullScreen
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
import platform.UIKit.systemBackgroundColor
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
        if (presenterOf(controller) == null) {
            // It can have left with one below it that UIKit has not finished with.
            onceGone(controller, completion)
        } else {
            dismissWithAllOver(controller, animated = true, onDismissed = completion)
        }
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
    /** Takes the place of the detent in [presentation]. */
    val contentHeight: NativeSheetContentHeight? = null,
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
    val presentationHost: IosPresentationHost,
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
        private val historyList = IosBackHistoryList(navigation.navigationBar).apply { keepOff() }

        /** Its height, where that is the height of the step on show. */
        val fit = SheetFitDetent()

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

        /** It left the screen with a controller below it and returns as it was. The caller never closed it. */
        var away = false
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

    init {
        presentationHost.onNoReturn = { presentationGaveUp(isFinal = true) }
    }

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
                // While it is away, UIKit would apply it to a sheet around the screen. It gets the detent as it returns.
                val sameHeight = previous?.presentation == next.presentation && previous.contentHeight == next.contentHeight
                if (!sheet.away && !sameHeight) applyDetent(sheet, next)
                reconcile(sheet, animated = true)
            }
        }
    }

    /**
     * True once [present] needs no turn: UIKit has taken the step sheet, or the caller has withdrawn its
     * request, which [present] then reports without the host.
     */
    fun isSettled(): Boolean = state?.presented != true || pendingSheet?.let(::isTaken) == true

    /** False only while UIKit cannot accept or has not yet confirmed a wanted presentation. */
    fun present(): Boolean = attempt().also { if (it) presentationHost.endTurn() }

    private fun attempt(): Boolean {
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
        current?.let { sheet ->
            if (!sheet.away || sheet.dismissing || request == null) return true
            val target = presentationHost.controllerOnMyTurn(returning = sheet.navigation) ?: return false
            presentationHost.release(sheet.navigation)
            sheet.away = false
            sheet.appeared = false
            return show(sheet, target, request).also { taken ->
                if (!taken && !sheet.appeared) keepAway(sheet)
            }
        }
        if (!requested || request == null) return true
        if (!request.presented) {
            // Withdrawn before anything reached the screen; the caller still waits for its completion.
            requested = false
            callbacks.onDismissed()
            return true
        }
        dropped.mapNotNull { it.get() }.firstOrNull { presentationHost.hasTaken(it.navigation) }?.let { late ->
            // UIKit took it after all. Its dismissal would also remove a sheet presented over it.
            // One that has been up leaves with the one below it. No completion follows, so it is only waited for.
            if (!late.appeared) {
                late.gone = false
                departing = late
            }
            return false
        }
        val target = presentationHost.controllerOnMyTurn() ?: return false
        requested = false
        return show(createPresentation(request), target, request)
    }

    private fun show(sheet: Presentation, target: UIViewController, request: IosStepSheetState): Boolean {
        current = sheet
        sheetPresenters.addObject(this)
        applyDetent(sheet, request)
        sheet.navigation.presentationController?.delegate = this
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

    /**
     * UIKit is about to take [controllers] away. A step sheet whose own screen goes with them does not return.
     * Gives what is to run once they have gone, or null when it does not return.
     */
    fun leftWith(controllers: List<UIViewController>): (() -> Unit)? {
        // One that is away already waits for the dismissal that took it first.
        val sheet = current?.takeUnless { it.dismissing || it.away } ?: return null
        if (sheet.navigation !in controllers || presentationHost.isWithin(controllers)) return null
        setAway(sheet)
        leavingControllers.addObject(sheet.navigation)
        // Its return is asked for only then, for the reason given in [IosSheetPresenter.leftWith].
        return {
            if (sheet === current && !sheet.dismissing) {
                presentationHost.keep(sheet.navigation)
                onceGone(sheet.navigation) {
                    if (sheet === current && !sheet.dismissing) callbacks.onPresentationNeeded()
                }
            }
        }
    }

    private fun setAway(sheet: Presentation) {
        if (pendingSheet === sheet) pendingSheet = null
        // It was on screen, even if its completion is still to come, so ending it needs no wait for that.
        sheet.appeared = true
        sheet.away = true
    }

    /** UIKit has refused a step sheet that was to return. The next attempt presents the same one. */
    private fun keepAway(sheet: Presentation) {
        setAway(sheet)
        presentationHost.keep(sheet.navigation)
    }

    /** True when the changed step sheet is to take the place of [controller]. */
    fun replaces(controller: UIViewController): Boolean =
        requested && departing?.navigation == controller && presentationHost in waitingHosts

    /**
     * The host never accepted the presentation, so the flow ends as a user dismissal would. While the old one is still
     * leaving, only if that [isFinal].
     */
    fun presentationGaveUp(isFinal: Boolean = false) {
        // The old one is still leaving. This keeps its place, and [left] or [IosPresentationHost.onNoReturn] follows.
        if (departing != null && presentationHost.isAwaitingDetachment()) return
        presentationHost.endTurn()
        if (disposed || departing != null && !isFinal) return
        val unaccepted = pendingSheet ?: current?.takeIf { it.away && !it.dismissing }
        if (!requested && unaccepted == null) return
        requested = false
        // The host lets go of one that it kept: it was on screen before, so [retire] ends it as well.
        if (unaccepted != null) drop(unaccepted)
        // One that the caller has closed meanwhile can open again at once.
        spent = state?.presented == true
        if (spent && unaccepted?.closeAccepted != true) callbacks.onDismissRequest()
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
        presentationHost.endTurn()
        sheetPresenters.removeObject(this)
        requested = false
        pendingSheet = null
        current?.let { sheet ->
            current = null
            retire(sheet)
        }
    }

    /** The height changes together with the step. After a swipe back it does so once the finger has let go. */
    @ObjCSignatureOverride
    override fun navigationController(
        navigationController: UINavigationController,
        willShowViewController: UIViewController,
        animated: Boolean,
    ) {
        val sheet = current ?: return
        if (navigationController != sheet.navigation) return
        val transition = navigationController.transitionCoordinator
        if (transition?.isInteractive() == true) {
            transition.notifyWhenInteractionChangesUsingBlock { context ->
                if (context?.isCancelled() == false) fitTo(sheet, willShowViewController)
            }
        } else {
            fitTo(sheet, willShowViewController)
        }
    }

    private fun fitTo(sheet: Presentation, step: UIViewController) {
        if (state?.contentHeight == null || sheet !== current || sheet.fit.root == step) return
        sheet.fit.moveTo(step)
        refitSheet(sheet.navigation)
    }

    @ObjCSignatureOverride
    override fun navigationController(
        navigationController: UINavigationController,
        didShowViewController: UIViewController,
        animated: Boolean,
    ) {
        val sheet = current ?: return
        if (navigationController != sheet.navigation) return
        fitTo(sheet, didShowViewController)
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
        val navigation = UINavigationController(navigationBarClass = stepNavigationBarClass, toolbarClass = null)
        val fullScreen = request.presentation == NativeStepPresentation.FullScreen
        val transparent = request.usesTransparentSheet
        if (fullScreen) {
            // UIModalPresentationFullScreen would take the caller's page out of the window. Its lifecycle, which the
            // steps use, would go down, and it would no longer hear of light and dark.
            navigation.modalPresentationStyle = UIModalPresentationOverFullScreen
            navigation.modalPresentationCapturesStatusBarAppearance = true
            navigation.view.backgroundColor = UIColor.systemBackgroundColor
        }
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
        return sheet
    }

    private fun applyDetent(sheet: Presentation, request: IosStepSheetState) {
        val presentation = request.presentation as? NativeStepPresentation.Sheet ?: return
        if (request.contentHeight != null && sheet.fit.root == null) sheet.fit.root = sheet.navigation.topViewController
        sheet.navigation.sheetPresentationController?.apply {
            detents = listOf(
                when {
                    request.contentHeight != null -> sheet.fit.create()
                    presentation.detent == NativeSheetDetent.Medium -> UISheetPresentationControllerDetent.mediumDetent()
                    else -> UISheetPresentationControllerDetent.largeDetent()
                },
            )
            prefersGrabberVisible = request.contentHeight?.showsGrabber ?: true
            // Otherwise UIKit gives it the whole screen of an iPhone on its side.
            prefersEdgeAttachedInCompactHeight = request.contentHeight != null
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
        // It could be waiting to return. No later attempt would give up its turn, and everything after it would wait.
        presentationHost.endTurn()
        if (!isTaken(sheet)) {
            drop(sheet)
            callbacks.onDismissed()
            return
        }
        sheet.dismissing = true
        if (pendingSheet === sheet) pendingSheet = null
        refresh(sheet)
        leave(sheet)
    }

    private fun supersede(sheet: Presentation) {
        spent = false
        requested = true
        if (isTaken(sheet)) {
            current = null
            if (pendingSheet === sheet) pendingSheet = null
            departing = sheet
            presentationHost.awaitTurn()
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
        if (!sheet.dismissing) leave(sheet)
    }

    /** Dismisses [sheet] once it has appeared. Nothing may be presented over it meanwhile: it would leave too. */
    private fun leave(sheet: Presentation) {
        leavingControllers.addObject(sheet.navigation)
        if (sheet.appeared) startDismissal(sheet)
    }

    private fun startDismissal(sheet: Presentation) {
        if (sheet.away) {
            // It is off the screen already, or leaves it with the one below. Asked to dismiss it again, UIKit
            // would also take away what is still attached to it and returns.
            presentationHost.release(sheet.navigation)
            onceGone(sheet.navigation) { left(sheet) }
        } else {
            driver.dismiss(sheet.navigation) { left(sheet) }
        }
    }

    private fun left(sheet: Presentation) {
        leavingControllers.removeObject(sheet.navigation)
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
        // Asked to go back, the caller removes its top step. If that is another one by now, it has already answered.
        val stillOnTop = state?.steps?.let { it.size == sheet.stack.size && it.last() == sheet.stack.last().value } == true
        sheet.swipedAway = sheet.stack.drop(shown.size) + sheet.swipedAway
        sheet.stack = sheet.stack.take(shown.size)
        if (state?.let(::isGuarded) == true) {
            reconcile(sheet, animated = false)
            return
        }
        if (!stillOnTop) {
            reconcile(sheet, animated = true)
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
