package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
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

    DisposableEffect(presenter) {
        onDispose { presenter.dispose() }
    }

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
            // Waiting for a superseded alert to finish showing is not a refusal, so it uses no retry.
            awaitFrame = { do withFrameNanos { } while (presenter.supersededIsStillShowing) },
            onGaveUp = { if (!presenter.hasAcceptedAlert()) currentDismissRequest.value() },
        )
    }
}

/** Owns one system alert controller for the lifetime of its calling composition. */
@OptIn(ExperimentalForeignApi::class)
internal class IosAlertPresenter(
    private val host: IosPresentationHost,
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
        controller.dismissViewControllerAnimated(
            flag = false,
            completion = onDismissed,
        )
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

    /** True while a replaced alert cannot be dismissed yet because UIKit is still showing it. */
    val supersededIsStillShowing: Boolean get() = retiring?.shown == false

    /** Checked when the retries run out: UIKit can take an alert on the last allowed frame. */
    fun hasAcceptedAlert(): Boolean = pendingPresentationState() == PendingPresentationState.Accepted

    fun present(
        spec: IosNativeAlertSpec,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
        onAdditional: () -> Unit = {},
    ): Boolean {
        val pendingState = pendingPresentationState()
        return when {
            pendingState == PendingPresentationState.Waiting -> false
            presented?.spec == spec -> true
            presented != null -> {
                retire(checkNotNull(presented))
                false
            }
            retiring != null -> false
            else -> requestPresentation(spec, onConfirm, onDismiss, onAdditional)
        }
    }

    private fun pendingPresentationState(): PendingPresentationState {
        val attempt = pending ?: return PendingPresentationState.None
        return when {
            attempt.shown || host.hasTaken(attempt.controller) -> {
                pending = null
                presented = attempt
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
        val target = host.topMostPresentableController() ?: return false
        lateinit var controller: UIViewController
        controller = controllerFactory(
            spec,
            { complete(controller, onConfirm) },
            { complete(controller, onAdditional) },
            { complete(controller, onDismiss) },
        )
        val attempt = Presentation(controller, spec)
        pending = attempt
        presentController(target, controller) {
            attempt.shown = true
            alertsLeavingOnceShown.removeObject(controller)
            attempt.onShown()
        }
        // UIKit can silently refuse this request. Acceptance is observed on a later frame, before
        // the retry driver reports success.
        return false
    }

    fun dispose() {
        val attempt = presented ?: pending ?: retiring ?: return
        presented = null
        pending = null
        retiring = null
        onceShown(attempt) { attempt.controller.dismissViewControllerAnimated(true, completion = null) }
    }

    private fun retire(attempt: Presentation) {
        presented = null
        retiring = attempt
        onceShown(attempt) {
            dismissController(attempt.controller) {
                if (retiring === attempt) retiring = null
            }
        }
    }

    /** Runs [dismiss] at once for an alert on screen, otherwise when UIKit has finished showing it. */
    private fun onceShown(attempt: Presentation, dismiss: () -> Unit) {
        if (attempt.shown) {
            dismiss()
        } else {
            alertsLeavingOnceShown.addObject(attempt.controller)
            attempt.onShown = dismiss
        }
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
