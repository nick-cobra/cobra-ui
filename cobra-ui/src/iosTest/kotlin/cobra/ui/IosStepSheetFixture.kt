package cobra.ui

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretObjCPointer
import kotlinx.cinterop.objcPtr
import platform.UIKit.UIAction
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIControlEventPrimaryActionTriggered
import platform.UIKit.UINavigationController
import platform.UIKit.UIPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.accessibilityPerformEscape
import platform.UIKit.navigationItem
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Stands in for UIKit's animations: completions run only when a test releases them. */
@OptIn(ExperimentalForeignApi::class)
internal class HeldStepDriver : IosStepPresentationDriver {
    val presented = mutableListOf<UIViewController>()
    val dismissed = mutableListOf<UIViewController>()
    var holdPresentations = false
    var interacting = false
    private val presentations = mutableListOf<() -> Unit>()
    private val dismissals = mutableListOf<() -> Unit>()
    private val interactions = mutableListOf<() -> Unit>()

    override fun present(target: UIViewController, controller: UIViewController, completion: () -> Unit) {
        presented += controller
        if (holdPresentations) presentations += completion else completion()
    }

    override fun dismiss(controller: UIViewController, completion: () -> Unit) {
        dismissed += controller
        dismissals += completion
    }

    override fun afterTransition(navigation: UINavigationController, action: () -> Unit): Boolean {
        if (interacting) interactions += action
        return interacting
    }

    fun completePresentations() = drain(presentations)

    /** UIKit lets go of the attempts it declined, and their completions never run. */
    fun forgetPresentations() {
        presented.clear()
        presentations.clear()
    }

    /** Releases every held dismissal, and keeps them so a repeated UIKit completion can be replayed. */
    fun completeDismissals(): List<() -> Unit> = dismissals.toList().also { drain(dismissals) }

    fun endInteraction() {
        interacting = false
        drain(interactions)
    }

    private fun drain(queue: MutableList<() -> Unit>) {
        val pending = queue.toList()
        queue.clear()
        pending.forEach { it() }
    }
}

@OptIn(ExperimentalForeignApi::class)
internal class StepSheetFixture(
    var state: IosStepSheetState = stepState("lists"),
) {
    val host = UIViewController(nibName = null, bundle = null)
    val driver = HeldStepDriver()
    val built = mutableListOf<Pair<Any, UIViewController>>()
    val events = mutableListOf<String>()
    var answer = NativeDismissResult.Accepted
    var liveGuard = false
    var hostReady = true

    /** UIKit records a presentation it takes at once, before its view is on screen. */
    var hostTakesPresentations = false

    /** An earlier attempt that UIKit takes after newer ones were asked for. */
    var takenLate: UIViewController? = null
    var presentationsOnScreen = true
    var presentationsNeeded = 0
    var settlesNeeded = 0

    /** As in the library, each caller has its own host object over the same screen. */
    fun presentationHost() = IosPresentationHost(
        root = host,
        presentedController = lookup@{
            if (it !== host) return@lookup null
            (takenLate ?: driver.presented.lastOrNull().takeIf { hostTakesPresentations })?.let(::asUIKitReturnsIt)
        },
        isDismissing = { false },
        isAttachedToWindow = { hostReady && (it === host || presentationsOnScreen) },
    )

    val presenter = IosStepSheetPresenter(
        presentationHost = presentationHost(),
        controllerFactory = { step, _ -> UIViewController(nibName = null, bundle = null).also { built += step to it } },
        callbacks = IosStepSheetCallbacks(
            onBackRequested = { events += "back" },
            onDismissRequest = { events += "request"; answer },
            onDismissAttempt = { events += "attempt" },
            onDismissed = { events += "dismissed" },
            onPresentationNeeded = { presentationsNeeded++ },
            onSettleNeeded = { settlesNeeded++ },
            isDismissGuarded = { liveGuard },
        ),
        driver = driver,
    )

    fun count(event: String) = events.count { it == event }

    fun show() {
        presenter.update(state)
        assertTrue(presenter.present(), "a free host must accept the step sheet")
    }

    fun change(transform: IosStepSheetState.() -> IosStepSheetState) {
        state = state.transform()
        presenter.update(state)
    }

    fun steps(vararg steps: String, titles: List<String?> = steps.map { null }) =
        change { copy(steps = steps.toList(), titles = titles) }

    val navigation: UINavigationController get() = driver.presented.last() as UINavigationController
    val controllers: List<UIViewController> get() = navigation.viewControllers.map { it as UIViewController }
    val root: UIViewController get() = controllers.first()
    val top: UIViewController get() = controllers.last()

    val closeItem: UIBarButtonItem get() = assertNotNull(root.navigationItem.leftBarButtonItem)
    val closeAction: UIAction get() = assertNotNull(closeItem.primaryAction)
    fun backActionOf(controller: UIViewController): UIAction = assertNotNull(controller.navigationItem.backAction)

    fun activate(action: UIAction) {
        val button = UIButton.buttonWithType(UIButtonTypeSystem)
        button.addAction(action, forControlEvents = UIControlEventPrimaryActionTriggered)
        button.sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
    }

    /** VoiceOver's escape gesture on the navigation bar. */
    fun escape(): Boolean = navigation.navigationBar.accessibilityPerformEscape()

    /** UIKit has already popped by the time it reports a committed interactive swipe. */
    fun commitSwipe() {
        navigation.popViewControllerAnimated(false)
        didShow()
    }

    fun didShow(of: UINavigationController = navigation) {
        presenter.navigationController(of, didShowViewController = of.viewControllers.last() as UIViewController, animated = true)
    }

    fun systemDidDismiss(controller: UIViewController = navigation) {
        presenter.presentationControllerDidDismiss(UIPresentationController(controller, host))
    }

    fun systemDidAttemptToDismiss(controller: UIViewController = navigation) {
        presenter.presentationControllerDidAttemptToDismiss(UIPresentationController(controller, host))
    }
}

/** UIKit's getters give Kotlin a new reference each time: equal to the controller, but not identical. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun asUIKitReturnsIt(controller: UIViewController): UIViewController =
    interpretObjCPointer(controller.objcPtr())

/** Runs [check] for every one of [cases], and names each that fails. */
internal fun <T> assertEach(vararg cases: Pair<String, T>, check: (T) -> Unit) = assertEquals(
    emptyList(),
    cases.mapNotNull { (name, case) -> runCatching { check(case) }.exceptionOrNull()?.let { "$name: ${it.message}" } },
)

internal fun stepState(vararg steps: String) = IosStepSheetState(
    steps = steps.toList(),
    titles = steps.map { null },
    dismissButtonTitle = "Close",
    presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large),
)
