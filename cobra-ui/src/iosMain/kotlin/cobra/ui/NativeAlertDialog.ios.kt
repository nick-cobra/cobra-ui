package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyle
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertActionStyleDestructive
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIViewController

private const val PRESENT_RETRY_FRAMES = 120
private const val PRESENT_ACCEPTANCE_GRACE_FRAMES = 60

/** UIKit-relevant alert content, deliberately excluding callbacks and Compose modifiers. */
internal data class IosNativeAlertSpec(
    val title: String,
    val message: String?,
    val confirmLabel: String,
    val confirmStyle: NativeDialogActionStyle,
    val confirmEnabled: Boolean,
    val additionalLabel: String?,
    val additionalStyle: NativeDialogActionStyle?,
    val additionalEnabled: Boolean?,
    val dismissLabel: String?,
    val dismissStyle: NativeDialogActionStyle?,
    val dismissEnabled: Boolean?,
)

@OptIn(ExperimentalForeignApi::class)
@Composable
public actual fun NativeAlertDialog(
    title: String,
    text: String?,
    confirm: NativeDialogAction,
    additional: NativeDialogAction?,
    dismiss: NativeDialogAction?,
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    androidConfirmButton: (@Composable () -> Unit)?,
    androidAdditionalButton: (@Composable () -> Unit)?,
    androidDismissButton: (@Composable () -> Unit)?,
) {
    val hostController = LocalUIViewController.current
    val presenter = remember(hostController) {
        IosAlertPresenter(host = IosPresentationHost(hostController))
    }
    NativeAlertPresentation(title, text, confirm, additional, dismiss, onDismissRequest, presenter)
}

@Composable
internal fun NativeAlertPresentation(
    title: String,
    text: String?,
    confirm: NativeDialogAction,
    additional: NativeDialogAction?,
    dismiss: NativeDialogAction?,
    onDismissRequest: () -> Unit,
    presenter: IosAlertPresenter,
) {
    val currentConfirm = rememberUpdatedState(confirm.onClick)
    val currentAdditional = rememberUpdatedState(additional?.onClick ?: {})
    val currentDismissAction = rememberUpdatedState(iosDismissCallback(dismiss, onDismissRequest))
    val currentDismissRequest = rememberUpdatedState(onDismissRequest)
    val spec = IosNativeAlertSpec(
        title = title,
        message = text,
        confirmLabel = confirm.label,
        confirmStyle = confirm.style,
        confirmEnabled = confirm.enabled,
        additionalLabel = additional?.label,
        additionalStyle = additional?.style,
        additionalEnabled = additional?.enabled,
        dismissLabel = dismiss?.label,
        dismissStyle = dismiss?.style,
        dismissEnabled = dismiss?.enabled,
    )

    fun gaveUp() {
        presenter.host.endTurn()
        if (!presenter.hasAcceptedAlert()) currentDismissRequest.value()
    }

    DisposableEffect(presenter) {
        presenter.host.onNoReturn = ::gaveUp
        onDispose { presenter.dispose() }
    }

    // Asks again, with every retry, for an alert that left with one below it.
    key(presenter.timesLost) {
        LaunchedEffect(presenter, spec) {
            presentWithRetry(
                driver = SheetPresentationDriver(retryBudget = PRESENT_RETRY_FRAMES),
                present = {
                    presenter.present(
                        spec = spec,
                        onConfirm = { currentConfirm.value() },
                        onDismiss = { currentDismissAction.value() },
                        onAdditional = { currentAdditional.value() },
                    )
                },
                awaitFrame = { presenter.host.awaitRetryFrame(presenter::isTaken) },
                onGaveUp = ::gaveUp,
            )
        }
    }
}

/** Owns one system alert controller for the lifetime of its calling composition. */
@OptIn(ExperimentalForeignApi::class)
internal class IosAlertPresenter(
    val host: IosPresentationHost,
    private val controllerFactory: (
        IosNativeAlertSpec,
        onConfirm: () -> Unit,
        onAdditional: () -> Unit,
        onDismiss: () -> Unit,
    ) -> UIViewController = { spec, onConfirm, onAdditional, onDismiss ->
        makeNativeAlertController(
            spec = spec,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            onAdditional = onAdditional,
        )
    },
    private val presentController: (
        target: UIViewController,
        controller: UIViewController,
        onPresented: () -> Unit,
    ) -> Unit = { target, controller, onPresented ->
        target.presentViewController(controller, animated = true, completion = onPresented)
    },
    private val dismissController: (
        controller: UIViewController,
        onDismissed: () -> Unit,
    ) -> Unit = { controller, onDismissed ->
        dismissWithAllOver(controller, animated = false, onDismissed = onDismissed)
    },
) {
    /** UIKit takes an alert before it has [shown] it. It is dismissed only after both. */
    private class Presentation(val controller: UIViewController, val spec: IosNativeAlertSpec) {
        var graceFramesRemaining: Int = PRESENT_ACCEPTANCE_GRACE_FRAMES
        var shown = false
        var onShown: () -> Unit = {}
    }

    private enum class PendingPresentationState {
        None,
        Waiting,
        Accepted,
    }

    private var presented: Presentation? = null
    private var pending: Presentation? = null
    private var retiring: Presentation? = null

    /** The one of [retiring] whose place the changed alert is to take. Null once that is up. */
    private var replaced: UIViewController? = null

    /** How often a wanted alert has left the screen with one below it. */
    var timesLost: Int by mutableIntStateOf(0)
        private set

    /** Checked when the retries run out: UIKit can take an alert on the last allowed frame. */
    fun hasAcceptedAlert(): Boolean = pendingPresentationState() == PendingPresentationState.Accepted

    /** True once UIKit has taken an alert that [present] has not reported yet. */
    fun isTaken(): Boolean = pending?.let { it.shown || host.hasTaken(it.controller) } == true

    fun present(
        spec: IosNativeAlertSpec,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
        onAdditional: () -> Unit = {},
    ): Boolean = attempt(spec, onConfirm, onDismiss, onAdditional).also { if (it) host.endTurn() }

    private fun attempt(
        spec: IosNativeAlertSpec,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
        onAdditional: () -> Unit,
    ): Boolean {
        val pendingState = pendingPresentationState()
        return when {
            pendingState == PendingPresentationState.Waiting -> false
            presented?.spec == spec -> true
            presented != null -> {
                retire(checkNotNull(presented))
                false
            }
            // UIKit can take an alert off the screen before it reports the dismissal.
            retiring?.let { host.hasTaken(it.controller) } == true -> false
            else -> requestPresentation(spec, onConfirm, onDismiss, onAdditional)
        }
    }

    private fun pendingPresentationState(): PendingPresentationState {
        val attempt = pending ?: return PendingPresentationState.None
        return when {
            attempt.shown || host.hasTaken(attempt.controller) -> {
                pending = null
                presented = attempt
                replaced = null
                PendingPresentationState.Accepted
            }
            attempt.graceFramesRemaining > 0 -> {
                attempt.graceFramesRemaining--
                PendingPresentationState.Waiting
            }
            else -> {
                pending = null
                PendingPresentationState.None
            }
        }
    }

    private fun requestPresentation(
        spec: IosNativeAlertSpec,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
        onAdditional: () -> Unit,
    ): Boolean {
        val target = host.controllerOnMyTurn() ?: return false
        lateinit var controller: UIViewController
        controller = controllerFactory(
            spec,
            { complete(controller, onConfirm) },
            { complete(controller, onAdditional) },
            { complete(controller, onDismiss) },
        )
        val attempt = Presentation(controller, spec)
        pending = attempt
        alertPresenters += this
        presentController(target, controller) {
            attempt.shown = true
            attempt.onShown()
        }
        // UIKit can silently refuse this request. Acceptance is observed on a later frame, before
        // the retry driver reports success.
        return false
    }

    /**
     * UIKit is about to take [controllers] away. An alert whose own screen goes with them does not return.
     * Gives what is to run once they have gone, or null when it does not return.
     */
    fun leftWith(controllers: List<UIViewController>): (() -> Unit)? {
        val attempt = presented ?: pending ?: return null
        if (attempt.controller !in controllers) return null
        presented = null
        pending = null
        // It was up, even if that has not been seen yet, and so has taken the place of another.
        replaced = null
        if (host.isWithin(controllers)) return null
        // Asked for again only then, for the reason given in [IosSheetPresenter.leftWith].
        return {
            val detachment = host.returnsAfter
            // Not when its caller has been told instead that it has closed.
            onceGone(attempt.controller) { if (host.returnsAfter === detachment) timesLost++ }
        }
    }

    /** True when the alert with changed content is to take the place of [controller], and still waits for that. */
    fun replaces(controller: UIViewController): Boolean = replaced == controller && host in waitingHosts

    fun dispose() {
        alertPresenters -= this
        host.endTurn()
        // A replaced alert that has shown is already being dismissed.
        val attempt = presented ?: pending ?: retiring?.takeUnless { it.shown } ?: return
        presented = null
        pending = null
        retiring = null
        replaced = null
        leave(attempt) { onDismissed ->
            dismissWithAllOver(attempt.controller, animated = true, onDismissed = onDismissed)
        }
    }

    private fun retire(attempt: Presentation) {
        presented = null
        retiring = attempt
        replaced = attempt.controller
        host.awaitTurn()
        leave(attempt) { onDismissed ->
            dismissController(attempt.controller) {
                onDismissed()
                if (retiring === attempt) {
                    retiring = null
                    replaced = null
                }
            }
        }
    }

    /** Runs [dismiss] at once for an alert on screen, otherwise when UIKit has finished showing it. */
    private fun leave(attempt: Presentation, dismiss: (onDismissed: () -> Unit) -> Unit) {
        leavingControllers.addObject(attempt.controller)
        attempt.onShown = { dismiss { leavingControllers.removeObject(attempt.controller) } }
        if (attempt.shown) attempt.onShown()
    }

    private fun complete(controller: UIViewController, callback: () -> Unit) {
        if (presented?.controller !== controller && pending?.controller !== controller) return
        presented = null
        pending = null
        callback()
    }
}

/** Creates the real UIKit alert and maps each semantic action role one-to-one. */
@OptIn(ExperimentalForeignApi::class)
internal fun makeNativeAlertController(
    spec: IosNativeAlertSpec,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    onAdditional: () -> Unit = {},
    actionFactory: IosAlertActionFactory = { title, style, handler ->
        UIAlertAction.actionWithTitle(title = title, style = style, handler = handler)
    },
): UIAlertController {
    val controller = UIAlertController.alertControllerWithTitle(
        title = spec.title,
        message = spec.message,
        preferredStyle = UIAlertControllerStyleAlert,
    )
    val confirm = actionFactory(
        spec.confirmLabel,
        spec.confirmStyle.toUiKitStyle(),
        { onConfirm() },
    )
    confirm.enabled = spec.confirmEnabled
    controller.addAction(confirm)
    spec.additionalLabel?.let { label ->
        controller.addAction(
            actionFactory(
                label,
                checkNotNull(spec.additionalStyle).toUiKitStyle(),
                { onAdditional() },
            ).also { it.enabled = checkNotNull(spec.additionalEnabled) },
        )
    }
    spec.dismissLabel?.let { label ->
        controller.addAction(
            actionFactory(
                label,
                checkNotNull(spec.dismissStyle).toUiKitStyle(),
                { onDismiss() },
            ).also { it.enabled = checkNotNull(spec.dismissEnabled) },
        )
    }
    if (spec.confirmStyle != NativeDialogActionStyle.Destructive) {
        controller.preferredAction = confirm
    }
    return controller
}

internal typealias IosAlertActionFactory = (
    title: String,
    style: UIAlertActionStyle,
    handler: (UIAlertAction?) -> Unit,
) -> UIAlertAction

internal fun iosDismissCallback(
    dismiss: NativeDialogAction?,
    onDismissRequest: () -> Unit,
): () -> Unit = dismiss?.onClick ?: onDismissRequest

@OptIn(ExperimentalForeignApi::class)
internal fun NativeDialogActionStyle.toUiKitStyle() = when (this) {
    NativeDialogActionStyle.Default -> UIAlertActionStyleDefault
    NativeDialogActionStyle.Cancel -> UIAlertActionStyleCancel
    NativeDialogActionStyle.Destructive -> UIAlertActionStyleDestructive
}
