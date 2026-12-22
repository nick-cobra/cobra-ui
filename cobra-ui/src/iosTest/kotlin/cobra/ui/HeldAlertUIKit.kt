package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIViewController

/**
 * A UIKit stand-in that records an alert as soon as it takes it, then holds the completion until
 * [show]. [events] lists what reached the screen's owner, in order.
 */
@OptIn(ExperimentalForeignApi::class)
internal class HeldAlertUIKit(
    /** Whether an alert's view is already in the window while it is still being shown. */
    private val attachedWhileShowing: Boolean = false,
    private val declines: Boolean = false,
    /** Whether a dismissal also waits, until [finishDismissal]. */
    private val holdsDismissals: Boolean = false,
    /** Whether the completion of a dismissal waits after the alert has gone, until [reportDismissal]. */
    private val holdsDismissalReports: Boolean = false,
    private val hostReady: () -> Boolean = { true },
) {
    class Alert(val name: String, val confirm: () -> Unit, private val onDismiss: (Alert, () -> Unit) -> Unit) :
        UIViewController(nibName = null, bundle = null) {
        override fun dismissViewControllerAnimated(flag: Boolean, completion: (() -> Unit)?) {
            onDismiss(this) { completion?.invoke() }
        }
    }

    val events = mutableListOf<String>()
    val alerts = mutableListOf<Alert>()
    val root = UIViewController(nibName = null, bundle = null)
    private val chain = mutableListOf(root)
    private val shown = mutableSetOf<UIViewController>()
    private val completions = mutableMapOf<UIViewController, () -> Unit>()
    private val leaving = mutableSetOf<UIViewController>()
    private var dismissal: () -> Unit = {}
    private var dismissalReport: () -> Unit = {}

    /** As in the library, each caller has its own host object over the same screen. */
    fun host(caller: UIViewController = root, parent: UIViewController? = null) = IosPresentationHost(
        root = caller,
        presentedController = { if (it in chain) chain.getOrNull(chain.indexOf(it) + 1) else null },
        isDismissing = { it in leaving },
        isAttachedToWindow = { if (it === root || it === caller) hostReady() else attachedWhileShowing || it in shown },
        parentController = { if (it === caller) parent else null },
    )

    /** A caller in a child of [parent], which does not itself report what [parent] presents. */
    fun childPresenter(parent: UIViewController = root) =
        presenter(host(caller = UIViewController(nibName = null, bundle = null), parent = parent))

    fun presenter(host: IosPresentationHost = host()) = IosAlertPresenter(
        host = host,
        controllerFactory = { spec, onConfirm, _, _ ->
            Alert(spec.title, onConfirm) { alert, onDismissed ->
                events += "dismiss ${alert.name}"
                leaving += alert
                dismissal = {
                    leaving -= alert
                    chain -= alert
                    dismissalReport = onDismissed
                    if (!holdsDismissalReports) onDismissed()
                }
                if (!holdsDismissals) dismissal()
            }.also { alerts += it }
        },
        presentController = { target, controller, onPresented ->
            events += "present ${(controller as Alert).name}" + if (target is Alert) " over an alert" else ""
            if (!declines) {
                chain += controller
                completions[controller] = onPresented
            }
        },
        dismissController = { controller, onDismissed ->
            controller.dismissViewControllerAnimated(false, completion = onDismissed)
        },
    )

    fun finishDismissal() = dismissal()

    fun reportDismissal() = dismissalReport()

    fun show(alert: Alert) {
        events += "shown ${alert.name}"
        shown += alert
        completions.getValue(alert).invoke()
    }
}
