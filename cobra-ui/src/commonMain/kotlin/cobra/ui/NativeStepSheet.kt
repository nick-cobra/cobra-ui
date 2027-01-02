package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** The caller's synchronous answer to a request to dismiss a whole step flow. */
public enum class NativeDismissResult {
    /** The caller will end the presentation, with `presented = false` or by leaving composition. */
    Accepted,

    /** The presentation stays and its close control is available again. */
    Refused,
}

/** How a step flow is presented on iOS. */
public sealed interface NativeStepPresentation {
    /** A sheet resting at [detent]. Android offers a partially expanded anchor only for Medium. */
    public data class Sheet(public val detent: NativeSheetDetent) : NativeStepPresentation

    /** The whole screen on iOS, with no interactive dismissal. Android shows an expanded sheet. */
    public data object FullScreen : NativeStepPresentation
}

/** True inside a step whose platform draws the step bar, with its close and Back controls. */
public val LocalNativeStepSheetChrome: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** Whether [NativeStepSheet] hosts each step on a native navigation stack. */
public expect val nativeStepSheetHostsSteps: Boolean

/**
 * Present a flow of steps in one native surface for as long as this call remains composed.
 *
 * The caller owns [steps], root first and never empty. The library mirrors that stack and reports
 * requests; it keeps no stack of its own and never removes a step by itself.
 *
 * iOS hosts each step on a navigation stack, in its own Compose root:
 * - [onBackRequested] reports a system Back tap or a committed edge swipe on a pushed step, and the
 *   caller removes that step. The edge swipe can begin only while [popGestureEnabled].
 * - A completed swipe is not reported if [steps] by then has another length or another last step. A
 *   change in the frame in which the swipe ends can come too late for that, so remove the step by its
 *   value, or check that it is still on top.
 * - [dismissButtonTitle] names the leading system Close on the root step; null leaves it out.
 * - Close calls [onDismissRequest], whose answer decides whether Close stays disabled.
 * - A swipe-down dismisses a sheet and then calls [onDismissRequest], ignoring its answer. With
 *   [confirmBeforeDismiss] the sheet stays and every attempt calls [onDismissAttempt] instead.
 * - [stepTitle] gives a step its plain bar title; null leaves the title empty.
 *
 * Android renders the top step in one modal bottom sheet and draws no bar, so the step content
 * supplies its own Back and close controls. Back, scrim and swipe hide the sheet and then call
 * [onDismissRequest] once, ignoring its answer. [confirmBeforeDismiss] has no effect there.
 *
 * [dismissGuarded] refuses every user exit and wins over [confirmBeforeDismiss]. [dismissGuard] is
 * consulted live at swipe, close, and Back admission so a guard raised after the last composed frame
 * still vetoes dismissal. Android also calls it during composition, so keep it fast and free of side
 * effects. Setting [presented] to false dismisses with animation while the caller
 * stays composed, and [onDismissed] runs once after a presentation has left the screen. Leaving
 * composition dismisses without it. [environment] supplies the live theme and feature owners, by default the ones around this call;
 * [modifier] applies to the Android surface. [background] selects opaque backing or transparent
 * system material for [NativeStepPresentation.Sheet]; [NativeStepPresentation.FullScreen] always
 * stays opaque.
 */
@Composable
public expect fun <S : Any> NativeStepSheet(
    steps: List<S>,
    onBackRequested: () -> Unit,
    popGestureEnabled: Boolean = true,
    stepTitle: (S) -> String? = { null },
    onDismissRequest: () -> NativeDismissResult,
    dismissButtonTitle: String?,
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
    presentation: NativeStepPresentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large),
    dismissGuarded: Boolean = false,
    confirmBeforeDismiss: Boolean = false,
    onDismissAttempt: () -> Unit = {},
    presented: Boolean = true,
    onDismissed: () -> Unit = {},
    modifier: Modifier = Modifier,
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
    dismissGuard: () -> Boolean = { false },
    stepContent: @Composable (S) -> Unit,
)

/**
 * A flow of steps in a sheet that is as high as the step on show, as described at [NativeSheet] with the same
 * [contentHeight]. On iOS the height changes together with the move to another step.
 * The other parameters are those of the function with a [NativeStepPresentation].
 */
@Composable
public expect fun <S : Any> NativeStepSheet(
    contentHeight: NativeSheetContentHeight,
    steps: List<S>,
    onBackRequested: () -> Unit,
    popGestureEnabled: Boolean = true,
    stepTitle: (S) -> String? = { null },
    onDismissRequest: () -> NativeDismissResult,
    dismissButtonTitle: String?,
    environment: NativePresentationEnvironment = rememberNativePresentationEnvironment(),
    dismissGuarded: Boolean = false,
    confirmBeforeDismiss: Boolean = false,
    onDismissAttempt: () -> Unit = {},
    presented: Boolean = true,
    onDismissed: () -> Unit = {},
    modifier: Modifier = Modifier,
    background: NativeSheetBackground = NativeSheetBackground.Opaque,
    dismissGuard: () -> Boolean = { false },
    stepContent: @Composable (S) -> Unit,
)

/** The native operation that makes a navigation stack match the caller's. None is a user pop. */
internal sealed class NativeStepOperation {
    internal data object Keep : NativeStepOperation()

    internal data object Push : NativeStepOperation()

    internal data class PopTo(val size: Int) : NativeStepOperation()

    internal data class SetStack(val animated: Boolean) : NativeStepOperation()
}

/** Steps are compared by equality; an unchanged visible step is replaced around without animation. */
internal fun nativeStepOperation(current: List<Any>, target: List<Any>): NativeStepOperation {
    require(target.isNotEmpty()) { "A step flow needs at least its root step" }
    val extendsCurrent = target.size > current.size && target.subList(0, current.size) == current
    val prefixOfCurrent = target.size < current.size && current.subList(0, target.size) == target
    return when {
        target == current -> NativeStepOperation.Keep
        extendsCurrent && target.size == current.size + 1 -> NativeStepOperation.Push
        prefixOfCurrent -> NativeStepOperation.PopTo(target.size)
        else -> NativeStepOperation.SetStack(animated = target.last() != current.lastOrNull())
    }
}
