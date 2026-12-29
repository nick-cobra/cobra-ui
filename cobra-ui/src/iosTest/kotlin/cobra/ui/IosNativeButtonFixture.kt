package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIColor
import platform.UIKit.UIContentSizeCategoryAccessibilityExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UIControlEventPrimaryActionTriggered
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UISegmentedControl
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIViewTintAdjustmentMode
import platform.UIKit.UIWindow
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal enum class TestTextSize(val category: String) {
    Default(UIContentSizeCategoryLarge!!),
    Largest(UIContentSizeCategoryAccessibilityExtraExtraExtraLarge!!),
}

/** Compose content in a real controller and window, with a text size the test chooses. */
@OptIn(ExperimentalForeignApi::class)
internal class ButtonWindow(val window: UIWindow, val root: UIView) {
    val buttons: List<UIButton> get() = root.withDescendants().filterIsInstance<UIButton>()
    val segmentedControls: List<UISegmentedControl> get() = root.withDescendants().filterIsInstance<UISegmentedControl>()

    /** The page's own tint as it is now, so grey while the page is dimmed. */
    val tint: Color get() = root.tintColor.toComposeColor(root.traitCollection)

    fun button(label: String): UIButton = buttons.single { it.configuration?.title == label }

    /** UIKit fills in a configuration once a button shows it, so compare with one that a plain button shows here. */
    fun resolved(configuration: UIButtonConfiguration): UIButtonConfiguration {
        val plain = UIButton.buttonWithConfiguration(configuration, primaryAction = null)
        root.addSubview(plain)
        settle()
        return plain.configuration!!.also { plain.removeFromSuperview() }
    }

    fun setTextSize(size: TestTextSize) {
        window.traitOverrides.setPreferredContentSizeCategory(size.category)
        settle()
    }

    fun setTint(color: UIColor) {
        window.tintColor = color
        settle()
    }

    /** Changes the page's traits, as the system does when it goes dark. */
    fun setStyle(style: UIUserInterfaceStyle) {
        window.overrideUserInterfaceStyle = style
        settle()
    }

    /** What UIKit does to the content behind an alert. */
    fun dimTint(dimmed: Boolean) {
        root.tintAdjustmentMode = if (dimmed) {
            UIViewTintAdjustmentMode.UIViewTintAdjustmentModeDimmed
        } else {
            UIViewTintAdjustmentMode.UIViewTintAdjustmentModeNormal
        }
        settle()
    }

    fun settle() = repeat(12) {
        window.layoutIfNeeded()
        NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.03))
    }
}

internal fun UIView.withDescendants(): List<UIView> = listOf(this) + subviews.flatMap { (it as UIView).withDescendants() }

@OptIn(ExperimentalForeignApi::class)
internal fun buttonWindow(
    content: @Composable () -> Unit,
    textSize: TestTextSize = TestTextSize.Default,
    tint: UIColor? = null,
    width: Double = 402.0,
    height: Double = 874.0,
    inspect: ButtonWindow.() -> Unit,
) {
    val controller = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) { content() }
    val window = UIWindow(frame = CGRectMake(0.0, 0.0, width, height))
    window.traitOverrides.setPreferredContentSizeCategory(textSize.category)
    if (tint != null) window.tintColor = tint
    window.rootViewController = controller
    window.hidden = false
    try {
        ButtonWindow(window, controller.view).apply {
            settle()
            inspect()
        }
    } finally {
        window.hidden = true
        window.rootViewController = null
    }
}

@OptIn(ExperimentalForeignApi::class)
internal val UIView.widthInPoints: Double get() = bounds.useContents { size.width }

@OptIn(ExperimentalForeignApi::class)
internal val UIView.heightInPoints: Double get() = bounds.useContents { size.height }

/** Send the events of a tap. UIKit sends them here whatever the control's state, so nothing but the button refuses. */
@OptIn(ExperimentalForeignApi::class)
internal fun UIButton.sendTap() {
    sendActionsForControlEvents(UIControlEventTouchUpInside)
    sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
}

@OptIn(ExperimentalForeignApi::class)
internal val UIButton.actions: List<UIAction>
    get() = buildList { enumerateEventHandlers { action, _, _, _, _ -> action?.let(::add) } }

/** Every line of the label is inside the button. */
@OptIn(ExperimentalForeignApi::class)
internal fun UIButton.assertLabelFits(message: String) {
    layoutIfNeeded()
    val label = titleLabel!!
    val needed = label.sizeThatFits(CGSizeMake(label.widthInPoints, Double.MAX_VALUE)).useContents { height }
    assertTrue(needed <= label.heightInPoints + 0.5, "$message: text needs $needed points, has ${label.heightInPoints}")
    assertEquals(0L, label.numberOfLines, message)
    assertEquals(NSTextAlignmentCenter, label.textAlignment, message)
    label.frame.useContents {
        assertTrue(origin.y >= 0 && origin.y + size.height <= heightInPoints + 0.5, "$message: label leaves the button")
        assertTrue(origin.x >= 0 && origin.x + size.width <= widthInPoints + 0.5, "$message: label leaves the button")
    }
}

/**
 * The first and last lines are clear of the button's round corners. Give the button a label of equal words, one to
 * a line, so that every line is as wide as the label's frame.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun UIButton.assertLinesClearTheCorners(message: String) {
    layoutIfNeeded()
    val font = titleLabel!!.font
    val radius = layer.cornerRadius
    titleLabel!!.frame.useContents {
        val side = minOf(origin.x, widthInPoints - origin.x - size.width)
        val top = origin.y + font.ascender - font.capHeight
        val bottom = heightInPoints - origin.y - size.height - font.descender
        for ((edge, distance) in listOf("first" to top, "last" to bottom)) {
            if (side >= radius || distance >= radius) continue
            val fromCentre = hypot(radius - side, radius - distance)
            assertTrue(fromCentre <= radius, "$message: the $edge line is ${fromCentre - radius} points outside a corner of $radius")
        }
    }
}
