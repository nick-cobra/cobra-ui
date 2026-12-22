package cobra.ui

import androidx.compose.runtime.withFrameNanos
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSHashTable
import platform.UIKit.UIViewController

/**
 * Alerts whose caller has let go, until UIKit has taken them away. One that UIKit is still showing is
 * dismissed as soon as it has shown. UIKit does not report it as being dismissed until then, but nothing
 * may be presented over it: the newcomer would leave with it. Every presenter has its own
 * [IosPresentationHost], so they share this. References are weak, and only an alert that is still
 * presented is in the way.
 */
@OptIn(ExperimentalForeignApi::class)
internal val leavingAlerts: NSHashTable = NSHashTable.weakObjectsHashTable()

/**
 * Resolves the scene-correct controller that can currently accept another UIKit presentation.
 *
 * Both sheets and alerts start from the `LocalUIViewController` supplied by the composition that
 * requested the presentation. Walking that controller's presented chain keeps nested presentations
 * over their real host and avoids the multi-scene ambiguity of `UIApplication`. A dismissing
 * controller makes the chain temporarily unavailable so [presentWithRetry] can wait a frame.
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
    fun topMostPresentableController(): UIViewController? {
        if (isBehindLeavingAlert()) return null
        var top = root
        while (true) {
            if (isDismissing(top) || !isAttachedToWindow(top)) return null
            top = presentedController(top) ?: return top
        }
    }

    /**
     * True once UIKit has taken [controller]. UIKit records that when it accepts the presentation,
     * before the view is on screen, and never for one it declines. Compared with `==`, because UIKit's
     * getters give Kotlin a new reference to the same controller each time.
     */
    internal fun hasTaken(controller: UIViewController): Boolean = takenControllers().any { it == controller }

    private fun containers(): Sequence<UIViewController> = generateSequence(root) { parentController(it) }

    private fun takenControllers(): Sequence<UIViewController> = containers().flatMap { owner ->
        generateSequence(presentedController(owner)) { presentedController(it) }
    }

    private fun isBehindLeavingAlert(): Boolean =
        (containers() + takenControllers()).any { leavingAlerts.containsObject(it) }

    /**
     * Awaits the frame of the next attempt, passing over those on which one of [leavingAlerts]
     * is in the way. Waiting for it is not a refusal, so it uses no retry.
     */
    internal suspend fun awaitRetryFrame(isWanted: () -> Boolean = { true }) {
        do withFrameNanos { } while (isWanted() && isBehindLeavingAlert())
    }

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
