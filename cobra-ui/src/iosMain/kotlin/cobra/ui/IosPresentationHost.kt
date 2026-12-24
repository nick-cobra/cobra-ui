package cobra.ui

import androidx.compose.runtime.withFrameNanos
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import platform.Foundation.NSHashTable
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import platform.UIKit.removeFromParentViewController
import platform.UIKit.transitionCoordinator
import platform.UIKit.willMoveToParentViewController
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSEC_PER_SEC
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/**
 * Alerts and sheets whose caller has let go, until UIKit has taken them away or the limit has passed. One that UIKit is still
 * showing is dismissed as soon as it has shown. UIKit does not report it as being dismissed until then,
 * but nothing may be presented over it: the newcomer would leave with it. Every presenter has its own
 * [IosPresentationHost], so they share this. References are weak, and only a controller that is still
 * presented is in the way. A sheet that is to return is here too, so that nothing inside it is presented
 * before it is back.
 */
@OptIn(ExperimentalForeignApi::class)
internal val leavingControllers: NSHashTable = NSHashTable.weakObjectsHashTable()

/** The presenters of alerts, each until its caller lets go. They hear when an alert leaves with one below it. */
internal val alertPresenters: MutableSet<IosAlertPresenter> = mutableSetOf()

/**
 * The same for [IosSheetPresenter] and [IosStepSheetPresenter]. These are UIKit objects, which cannot also
 * share a Kotlin interface, and like UIKit's own delegates they are held weakly.
 */
@OptIn(ExperimentalForeignApi::class)
internal val sheetPresenters: NSHashTable = NSHashTable.weakObjectsHashTable()

/**
 * The hosts of all alerts and sheets that ask to be presented, in the order in which they take turns. One
 * that asks joins at the end. Those that left with one below them, and one whose changed content replaces
 * it, go to the front in the order they had. Each is here until it is up, its caller lets go or the limit has passed.
 */
internal val waitingHosts: MutableList<IosPresentationHost> = mutableListOf()

/**
 * Tells the presenter of the last of [controllers] that UIKit is about to take them all away. Gives its
 * host and what is to run once they have gone, or null when that one does not return.
 */
@OptIn(ExperimentalForeignApi::class)
private fun leftWith(controllers: List<UIViewController>): Pair<IosPresentationHost, () -> Unit>? =
    alertPresenters.firstNotNullOfOrNull { presenter -> presenter.leftWith(controllers)?.let { presenter.host to it } }
        ?: sheetPresenters.allObjects.firstNotNullOfOrNull { presenter ->
            when (presenter) {
                is IosSheetPresenter -> presenter.leftWith(controllers)?.let { presenter.presentationHost to it }
                is IosStepSheetPresenter -> presenter.leftWith(controllers)?.let { presenter.presentationHost to it }
                else -> null
            }
        }

/** The host that presents a changed alert or sheet in the place of [controller], if there is one. */
@OptIn(ExperimentalForeignApi::class)
private fun hostReplacing(controller: UIViewController): IosPresentationHost? =
    alertPresenters.firstOrNull { it.replaces(controller) }?.host
        ?: sheetPresenters.allObjects.firstNotNullOfOrNull { presenter ->
            when (presenter) {
                is IosSheetPresenter -> presenter.presentationHost.takeIf { presenter.replaces(controller) }
                is IosStepSheetPresenter -> presenter.presentationHost.takeIf { presenter.replaces(controller) }
                else -> null
            }
        }

/**
 * Takes [controller] off the screen. UIKit cannot keep what is over it, so an alert or a sheet there that
 * is still wanted is presented again.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun dismissWithAllOver(
    controller: UIViewController,
    animated: Boolean,
    onDismissed: () -> Unit = {},
    framesLeft: Int = WAIT_LIMIT_FRAMES,
    presenter: UIViewController? = presenterOf(controller),
) {
    val left = {
        leavingControllers.removeObject(controller)
        onDismissed()
    }
    // It leaves with another already, such as a sheet inside one that closes. Asked again, UIKit would take
    // away what is still attached to it.
    if (detachments.any { controller in it.leaving }) return onceGone(controller, left)
    leavingControllers.addObject(controller)
    val over = generateSequence(controller.presentedViewController) { it.presentedViewController }.toList()
    val leaving = listOf(controller) + over
    val named = controller.presentingViewController
    val from = named ?: presenter?.takeIf { isAttached(controller, it) }
    val below = generateSequence(from) { it.presentingViewController }.toList()
    // Only its presenter still names it. That one is about to leave as well, or UIKit has not finished.
    val isHalfDetached = named == null && from != null
    val isMoving = isHalfDetached || leaving.any { it.isBeingPresented() || it.isBeingDismissed() } ||
        below.any { it.isBeingDismissed() }
    if (isMoving && framesLeft > 0) {
        // A precaution: UIKit may drop a dismissal asked for while one of them is still arriving or leaving.
        onNextFrame {
            val now = controller.presentingViewController ?: presenter
            if (now == null || !isAttached(controller, now)) {
                onceGone(controller, left)
            } else {
                dismissWithAllOver(controller, animated, onDismissed, framesLeft - 1, now)
            }
        }
        return
    }
    // From the lowest up: what is inside a sheet returns only if that sheet does.
    val gone = mutableListOf(controller)
    val returning = mutableListOf<Pair<IosPresentationHost, () -> Unit>>()
    // One that UIKit has taken away already is dismissed late, and what replaces it has its place by now.
    val replacing = if (from == null && over.isEmpty()) null else hostReplacing(controller)
    val hosts = listOfNotNull(replacing).toMutableList()
    over.forEach { upper ->
        leftWith(gone + upper)?.let { (host, onGone) ->
            hosts += host
            returning += host to onGone
        } ?: run {
            hostReplacing(upper)?.let { hosts += it }
            gone += upper
        }
    }
    val detachment = Detachment(from, leaving, hosts, left)
    // Any that are away already were over these.
    waitingHosts.removeAll(hosts)
    waitingHosts.addAll(0, hosts)
    hosts.forEach { it.returnsAfter = detachment }
    // Asked of a controller that presents another, a dismissal removes only that other one.
    val owner = from.takeIf { over.isNotEmpty() } ?: controller
    val window = (leaving + below).firstNotNullOfOrNull { it.viewIfLoaded?.window }
    detachments += detachment
    var hasEnded = false
    owner.dismissViewControllerAnimated(animated) {
        hasEnded = true
        if (detachment.hasGivenUp) return@dismissViewControllerAnimated
        detachment.window = window
        // At once, while UIKit still attaches each to the one below it: it can need longer to detach them than
        // Compose waits for a page that belongs to no window.
        // One that has had its turn since, in another window, waits no more.
        returning.forEach { (host, onGone) -> if (host.returnsAfter === detachment) onGone() }
        endOnceDetached(detachment)
    }
    // Not kept before: UIKit would find each in the chain of the other, without an end.
    fun watch() {
        if (hasEnded) return
        if (detachment.framesLeft-- == 0) detachment.giveUp() else onNextFrame(::watch)
    }
    watch()
}

/**
 * [leaving] are asked to leave, and UIKit attaches each to the one before it, and the first to its [presenter], until
 * that is undone. None of them is presented anywhere meanwhile, also not when its screen has moved to another window:
 * UIKit refuses a sheet that is still attached, and would show again what is attached to a sheet. [hosts] wait to
 * present again what they lost with them, from the lowest up.
 *
 * All of it ends within a limit, and then [onEnd] runs. If UIKit has not finished by then, nothing returns, and each
 * caller hears that what it had open has closed. While UIKit still dismisses, that is in the way by itself.
 */
@OptIn(ExperimentalForeignApi::class)
internal class Detachment(
    private val presenter: UIViewController?,
    val leaving: List<UIViewController>,
    private val hosts: List<IosPresentationHost> = emptyList(),
    private val onEnd: () -> Unit = {},
) {
    /** Set once they have left it. Nothing at all is presented there until they are detached. */
    var window: UIWindow? = null

    /** For the dismissal and for UIKit to detach them, together. */
    var framesLeft = WAIT_LIMIT_FRAMES
    val whenDetached = mutableListOf<() -> Unit>()

    var hasGivenUp = false
        private set

    fun isDetached(): Boolean =
        (listOfNotNull(presenter) + leaving).zipWithNext().none { (lower, upper) -> isAttached(upper, lower) }

    fun giveUp() {
        hasGivenUp = true
        detachments -= this
        hosts.forEach { host ->
            if (host.returnsAfter === this) host.reportNoReturn()
        }
        end()
    }

    fun end() {
        onEnd()
        detachments -= this
        val actions = whenDetached.toList()
        whenDetached.clear()
        actions.forEach { it() }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal val detachments: MutableList<Detachment> = mutableListOf()

/** Runs [action] once [controller], which has been asked to leave with another, is gone or the limit has passed. */
@OptIn(ExperimentalForeignApi::class)
internal fun onceGone(controller: UIViewController, action: () -> Unit) {
    detachments.firstOrNull { controller in it.leaving }?.let { it.whenDetached += action } ?: action()
}

/**
 * Ends [detachment] once UIKit has detached each that left from the one before it. It does so by itself, a few frames
 * after an alert has gone, and raises an exception if what was over that alert is presented elsewhere before.
 */
private fun endOnceDetached(detachment: Detachment) {
    when {
        detachment.isDetached() -> detachment.end()
        detachment.framesLeft-- == 0 -> detachment.giveUp()
        else -> onNextFrame { endOnceDetached(detachment) }
    }
}

private fun onNextFrame(action: () -> Unit) {
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, NANOS_PER_FRAME), dispatch_get_main_queue(), action)
}

/**
 * What presents [controller], also when only that one still names it. Null once UIKit has let go of both. Under a
 * full-screen one, only that has the window.
 */
internal fun presenterOf(controller: UIViewController): UIViewController? {
    controller.presentingViewController?.let { return it }
    val window = generateSequence(controller) { it.presentedViewController }
        .firstNotNullOfOrNull { it.viewIfLoaded?.window }
    return generateSequence(window?.rootViewController) { it.presentedViewController }
        .firstOrNull { it.presentedViewController == controller }
}

private fun isAttached(upper: UIViewController, lower: UIViewController): Boolean =
    upper.presentingViewController == lower || lower.presentedViewController == upper

/** 20 seconds, in steps of 1/60 of a second. On iOS 18 UIKit now and then takes 10 seconds for one transition. */
internal const val WAIT_LIMIT_FRAMES: Int = 1_200
private val NANOS_PER_FRAME: Long = NSEC_PER_SEC.toLong() / 60

/** As much of the time between two frames as counts for the limit. More is a pause, such as in the background. */
private val LONGEST_FRAME_NANOS: Long = NSEC_PER_SEC.toLong() / 10

/**
 * Resolves the scene-correct controller that can currently accept another UIKit presentation.
 *
 * Both sheets and alerts start from the `LocalUIViewController` supplied by the composition that
 * requested the presentation. Walking that controller's presented chain keeps nested presentations
 * over their real host and avoids the multi-scene ambiguity of `UIApplication`. A dismissing
 * controller makes the chain temporarily unavailable so [presentWithRetry] can wait a frame. It is also
 * unavailable while alerts or sheets of this library in the same window wait for their turn or are being removed.
 *
 * Controller inspection is injectable for hosts that provide their own containment model.
 */
@OptIn(ExperimentalForeignApi::class)
public class IosPresentationHost(
    private val root: UIViewController,
    private val presentedController: (UIViewController) -> UIViewController? = {
        it.presentedViewController
    },
    private val isDismissing: (UIViewController) -> Boolean = { it.isBeingDismissed() },
    private val isAttachedToWindow: (UIViewController) -> Boolean = { controller ->
        var candidate: UIViewController? = controller
        var attached = false
        while (candidate != null) {
            if (candidate.viewIfLoaded?.window != null) {
                attached = true
                break
            }
            candidate = candidate.parentViewController
        }
        attached
    },
    private val parentController: (UIViewController) -> UIViewController? = {
        it.parentViewController
    },
) {
    /** Whether UIKit still animates a change around a controller. A presentation over it then has no certain answer. */
    internal var isInTransition: (UIViewController) -> Boolean = { it.transitionCoordinator != null }

    /** The dismissal that took away what is to be presented again, as it was or with changed content. */
    internal var returnsAfter: Detachment? = null
    private val isReturning get() = returnsAfter != null

    /** Tells the caller that what waited to return has closed: UIKit has not finished with it within the limit. */
    internal var onNoReturn: () -> Unit = {}

    /** How often [onNoReturn] has run. An attempt that finds another number after its wait ends. */
    private var timesReported = 0

    internal fun reportNoReturn() {
        returnsAfter = null
        timesReported++
        onNoReturn()
    }

    /** The sheet that is to return, once it has asked for its turn. */
    private var returningSheet: UIViewController? = null

    /** Whether it waits for the end of a transition in [chain]. */
    private var isHeldUp = false

    /** How long this host has waited at a stretch without a retry, and for no other host. */
    private var nanosWaited = 0L
    private var lastFrameNanos = 0L

    fun topMostPresentableController(): UIViewController? {
        if (isBehindAnother() || isReturning && isBehindArrival()) return null
        var top = root
        while (true) {
            if (isDismissing(top)) return null
            val over = presentedController(top)
            if (!isAttachedToWindow(top) && (over == null || cover() == null)) return null
            top = over ?: return top
        }
    }

    /**
     * True once UIKit has taken [controller]. UIKit records that when it accepts the presentation,
     * before the view is on screen, and never for one it declines. Compared with `==`, because UIKit's
     * getters give Kotlin a new reference to the same controller each time.
     */
    internal fun hasTaken(controller: UIViewController): Boolean = takenControllers().any { it == controller }

    /** True when this host is in one of [controllers], and so leaves the screen with it. */
    internal fun isWithin(controllers: List<UIViewController>): Boolean = containers().any { it in controllers }

    /**
     * Asks for a turn among [waitingHosts], and gives the controller over which to present once it has come.
     * A sheet that was away is [returning]. It also waits, still attached to its screen, for a transition where
     * it returns: UIKit then takes or refuses it at once, and a refused one can be kept before Compose looks for
     * its window.
     */
    internal fun controllerOnMyTurn(returning: UIViewController? = null): UIViewController? {
        awaitTurn()
        returningSheet = returning
        isHeldUp = returning != null && !isBehindDetachment() && chain().any(isInTransition)
        return if (isHeldUp) null else topMostPresentableController()
    }

    /** Joins [waitingHosts], unless it is there. */
    internal fun awaitTurn() {
        if (this !in waitingHosts) waitingHosts += this
    }

    /** True while a [Detachment] is to give this its turn, or to tell its caller that nothing returns. */
    internal fun isAwaitingDetachment(): Boolean = returnsAfter in detachments

    /** Leaves [waitingHosts]: what this host presents is up, or no longer wanted. */
    internal fun endTurn() {
        waitingHosts.remove(this)
        returnsAfter = null
        returningSheet = null
        isHeldUp = false
        nanosWaited = 0
    }

    /**
     * Keeps a [sheet] that is to return attached to the screen without showing it. Compose checks twice a
     * second whether a page still belongs to a window, itself or through its parent, that one's parent and so on, and
     * forgets what the page remembered if not. So it may be kept in a sheet that is kept as well. UIKit raises an
     * exception for a child that its parent, or a controller around that one, still presents. So a sheet from inside
     * another sheet is kept in what is around that one until then.
     */
    internal fun keep(sheet: UIViewController) {
        leavingControllers.addObject(sheet)
        attach(sheet)
    }

    private fun attach(sheet: UIViewController) {
        if (!leavingControllers.containsObject(sheet) || sheet.parentViewController != null) return
        val around = containers().toList()
        val parent = around.drop(around.indexOfLast { isAttached(sheet, it) } + 1).firstOrNull()
            ?: return onNextFrame { attach(sheet) }
        parent.addChildViewController(sheet)
        sheet.didMoveToParentViewController(parent)
    }

    /** Ends the wait of a [sheet] that was to return: it is about to be presented, or no longer wanted. */
    internal fun release(sheet: UIViewController) {
        leavingControllers.removeObject(sheet)
        if (sheet.parentViewController == null) return
        sheet.willMoveToParentViewController(null)
        sheet.removeFromParentViewController()
    }

    /**
     * The uppermost controller over the screen of this host. A full-screen one takes what is under it out of
     * the window, and UIKit still accepts another over it. Null for a screen that is not under it but out of
     * the window for another reason, such as another tab.
     */
    private fun cover(): UIViewController? {
        val lowest = presentedController(root) ?: return null
        val covered = lowest.presentingViewController?.viewIfLoaded ?: return null
        if (root.viewIfLoaded?.isDescendantOfView(covered) != true) return null
        return generateSequence(lowest) { presentedController(it) }.last()
    }

    /** Also for a screen in a hidden tab: UIKit presents over the tab controller, so it takes its turn as well. */
    private fun window(): UIWindow? =
        containers().firstNotNullOfOrNull { it.viewIfLoaded?.window } ?: cover()?.viewIfLoaded?.window

    private fun containers(): Sequence<UIViewController> = generateSequence(root) { parentController(it) }

    private fun takenControllers(): Sequence<UIViewController> = containers().flatMap { owner ->
        generateSequence(presentedController(owner)) { presentedController(it) }
    }

    private fun isBehindLeavingController(): Boolean =
        (containers() + takenControllers()).any { leavingControllers.containsObject(it) }

    /** True until everything whose turn is before this is up. None waits for a host in no window: it cannot present. */
    private fun isBehindWaitingHost(): Boolean {
        if (waitingHosts.isEmpty()) return false
        val window = window() ?: return false
        return waitingHosts.takeWhile { it !== this }.any { it.window() == window }
    }

    /**
     * True while something under this still arrives. What [isReturning] is not presented over it, because UIKit can
     * neither take nor refuse a sheet then. Anything new is: it keeps nothing, and UIKit may end an arrival for it.
     */
    private fun isBehindArrival(): Boolean = (containers() + takenControllers()).any { it.isBeingPresented() }

    /** Also for a controller that no presenter of this library knows, such as a UIKit modal of the app. */
    private fun isBehindDismissal(): Boolean = chain().any(isDismissing)

    private fun chain(): Sequence<UIViewController> = generateSequence(root) { presentedController(it) }

    private fun isBehindDetachment(): Boolean {
        if (detachments.isEmpty()) return false
        val window = window()
        val sheet = returningSheet
        return detachments.any { (window != null && it.window == window) || sheet != null && sheet in it.leaving }
    }

    private fun isBehindAnother(): Boolean =
        isBehindDetachment() || isBehindLeavingController() || isBehindWaitingHost()

    /**
     * Awaits the frame of the next attempt, passing over those on which one of [leavingControllers] or
     * [waitingHosts] is in the way, one of [detachments] is not complete, a controller of the chain is being
     * dismissed, or a sheet that is to return [isHeldUp]. Waiting for it is not a refusal, so it uses no retry.
     * An arrival is passed over only for what [isReturning]. No wait is endless: after [WAIT_LIMIT_FRAMES] each
     * frame uses a retry, so that the caller hears of a transition that UIKit never ends. Only for the one whose turn
     * it is, so that the others still have theirs. That is a time, however many frames the display shows, but a pause
     * counts only as [LONGEST_FRAME_NANOS]. Nor does it count while [isAwaitingDetachment]: that ends within a limit of its own.
     * The wait ends when the attempt [isSettled]: UIKit has taken what is presented, or the caller has let go.
     * The whole attempt ends once [onNoReturn] has told the caller that nothing returns.
     */
    internal suspend fun awaitRetryFrame(isSettled: () -> Boolean = { false }) {
        do {
            val reported = timesReported
            val now = withFrameNanos { it }
            val passed = (now - lastFrameNanos).coerceIn(0, LONGEST_FRAME_NANOS)
            lastFrameNanos = now
            if (timesReported != reported) throw CancellationException("UIKit has not finished within the limit")
            val waits = !isSettled() && mustWait()
            nanosWaited = if (waits && !isBehindWaitingHost() && !isAwaitingDetachment()) nanosWaited + passed else 0
        } while (waits && nanosWaited <= WAIT_LIMIT_FRAMES * NANOS_PER_FRAME)
    }

    private fun mustWait(): Boolean =
        isBehindAnother() || isBehindDismissal() || isReturning && isBehindArrival() ||
            isHeldUp && chain().any(isInTransition)

    fun containsPresentedController(controller: UIViewController): Boolean {
        var owner: UIViewController? = root
        while (true) {
            val ownerController = owner ?: break
            var current: UIViewController? = ownerController
            while (current != null) {
                val currentController = current
                if (isDismissing(currentController) || !isAttachedToWindow(currentController)) {
                    break
                }
                if (currentController == controller) return true
                current = presentedController(currentController)
            }
            owner = parentController(ownerController)
        }
        return false
    }
}
