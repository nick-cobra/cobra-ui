package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIAction
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIEvent
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UISwitch
import platform.UIKit.UIView
import platform.UIKit.accessibilityLabel
import platform.darwin.NSObject
import kotlin.math.abs
import kotlin.math.ceil

private val MinimumHeight = 44.dp

// Configuration B in docs/trials/ios-glass-button.md.
@OptIn(ExperimentalComposeUiApi::class)
private val SwitchInterop = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(),
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)

/** Touches pass to the Compose content around the switch, which is also what a screen reader finds. */
@OptIn(ExperimentalComposeUiApi::class)
private val DisplayOnlyInterop = UIKitInteropProperties(
    interactionMode = null,
    isNativeAccessibilityEnabled = false,
    placedAsOverlay = true,
)

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun PlatformSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier,
    enabled: Boolean,
    contentDescription: String?,
) {
    // UIKit's switch does not follow the tint of its page, so without an accent of the app's own it stays green.
    val accent = LocalCobraThemeSource.current?.arguments?.accent
    val interactive = onCheckedChange != null
    val host = remember { IosNativeSwitchHost() }
    // Read here, so that each change by the person ends in an update that puts the app's value back.
    host.changes
    SideEffect { host.update(checked, onCheckedChange, enabled, contentDescription.takeIf { interactive }, accent) }
    DisposableEffect(host) {
        onDispose(host::dispose)
    }
    // Compose reads the interop properties once, so a new container takes the same switch.
    key(interactive) {
        Layout(
            content = {
                UIKitView(factory = { ScrollEdgeClip(host.container) }, properties = if (interactive) SwitchInterop else DisplayOnlyInterop)
            },
            modifier = modifier,
        ) { measurables, constraints ->
            val (width, height) = host.view.intrinsicContentSize.useContents {
                ceil(width * density).toInt() to ceil(height * density).toInt()
            }
            val touchHeight = if (interactive) maxOf(height, MinimumHeight.roundToPx()) else height
            val view = measurables.single().measure(Constraints.fixed(width, touchHeight))
            val outerWidth = constraints.constrainWidth(width)
            val outerHeight = constraints.constrainHeight(touchHeight)
            layout(outerWidth, outerHeight) { view.place((outerWidth - width) / 2, (outerHeight - touchHeight) / 2) }
        }
    }
}

/**
 * UIKit's switch can take a drag in any direction as one of its thumb, as seen on iOS 18 and 26. A vertical one then
 * flips it, and Compose cannot scroll. The recognizers of the switch therefore wait for this one's. A tap or a
 * sideways drag fails it, and they go on. A vertical drag makes them let go of the touch. It fails then too, because
 * one that begins would take the touch from Compose.
 */
@OptIn(ExperimentalForeignApi::class)
private class VerticalDragDelegate(private val view: UISwitch) : NSObject(), UIGestureRecognizerDelegateProtocol {
    override fun gestureRecognizerShouldBegin(gestureRecognizer: UIGestureRecognizer): Boolean {
        val vertical = (gestureRecognizer as UIPanGestureRecognizer).translationInView(view).useContents { abs(y) > abs(x) }
        if (vertical) {
            for (recognizer in view.recognizers()) {
                if (recognizer == gestureRecognizer || !recognizer.enabled) continue
                // UIKit's way to cancel a recognizer for the current touch.
                recognizer.enabled = false
                recognizer.enabled = true
            }
        }
        return false
    }

    override fun gestureRecognizer(
        gestureRecognizer: UIGestureRecognizer,
        shouldBeRequiredToFailByGestureRecognizer: UIGestureRecognizer,
    ): Boolean = shouldBeRequiredToFailByGestureRecognizer.view?.isDescendantOfView(view) == true

    private fun UIView.recognizers(): List<UIGestureRecognizer> =
        gestureRecognizers.orEmpty().map { it as UIGestureRecognizer } + subviews.flatMap { (it as UIView).recognizers() }
}

/** Holds the switch in the middle of its height, and gives it the touches above and below it. */
@OptIn(ExperimentalForeignApi::class)
private class SwitchContainer(private val switch: UISwitch) : UIView(frame = CGRectZero.readValue()) {
    init {
        addSubview(switch)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val (width, height) = bounds.useContents { size.width to size.height }
        val switchHeight = switch.intrinsicContentSize.useContents { this.height }
        switch.setFrame(CGRectMake(0.0, (height - switchHeight) / 2, width, switchHeight))
    }

    override fun hitTest(point: CValue<CGPoint>, withEvent: UIEvent?): UIView? {
        if (!pointInside(point, withEvent)) return null
        val (top, bottom) = switch.frame.useContents { origin.y to origin.y + size.height }
        val onSwitch = point.useContents { CGPointMake(x, y.coerceIn(top + 1, bottom - 1)) }
        return switch.hitTest(convertPoint(onSwitch, toView = switch), withEvent)
    }
}

@OptIn(ExperimentalForeignApi::class)
private class IosNativeSwitchHost {
    private val action = NativeSwitchAction()
    val view = UISwitch(frame = CGRectZero.readValue())

    val container: UIView = SwitchContainer(view)

    // UIKit holds the delegate weakly.
    private val verticalDrag = VerticalDragDelegate(view)

    var changes by mutableIntStateOf(0)
        private set

    // The switch retains this action, which holds the switch and this host. [dispose] takes it away again.
    private val nativeAction = UIAction.actionWithHandler {
        action(view.on)
        changes++
    }

    init {
        view.addAction(nativeAction, forControlEvents = UIControlEventValueChanged)
        view.addGestureRecognizer(UIPanGestureRecognizer(target = null, action = null).also { it.delegate = verticalDrag })
    }

    fun update(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean, label: String?, accent: Color?) {
        action.update(onCheckedChange, enabled)
        if (view.on != checked) view.setOn(checked, animated = view.window != null)
        if (view.enabled != enabled) view.enabled = enabled
        view.onTintColor = accent?.toUIColor()
        view.accessibilityLabel = label
    }

    fun dispose() {
        action.retire()
        view.removeAction(nativeAction, forControlEvents = UIControlEventValueChanged)
    }
}
