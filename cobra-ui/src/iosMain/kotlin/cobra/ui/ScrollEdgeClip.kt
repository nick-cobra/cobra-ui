package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.UIView

/** Room for what a control draws outside its frame, such as the glow of pressed glass. Any larger number does as well. */
private const val ROOM = 200.0

/** Less than a pixel. Compose rounds frames to whole pixels. */
private const val ROUNDING = 0.1

/**
 * Cuts [control] off where its Compose scroll area ends.
 *
 * Compose puts an embedded view in a view of its own that has the frame of the visible part. It clips there, but not for
 * an overlay. Clipping all of it would also cut off what a control draws beside its frame: glass, a shadow, and the sides
 * of a `UISwitch`, which is wider than it says. So this cuts only at a side where a part of the control is hidden.
 */
@OptIn(ExperimentalForeignApi::class)
internal class ScrollEdgeClip(private val control: UIView) : UIView(frame = CGRectZero.readValue()) {
    private val clip = UIView(frame = CGRectZero.readValue())

    // Follows Compose's view. A change of its frame lays this view out, in the same transaction as Compose's change.
    private val visiblePart = UIView(frame = CGRectZero.readValue()).apply {
        hidden = true
        translatesAutoresizingMaskIntoConstraints = false
    }

    private var followsCompose = false

    init {
        clip.addSubview(control)
        addSubview(clip)
        addSubview(visiblePart)
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        // Compose's view, around the one that keeps the full size of the control. Neither changes for this view.
        val composeView = superview?.superview
        if (window == null || composeView == null || followsCompose) return
        followsCompose = true
        NSLayoutConstraint.activateConstraints(
            listOf(
                visiblePart.leftAnchor.constraintEqualToAnchor(composeView.leftAnchor),
                visiblePart.rightAnchor.constraintEqualToAnchor(composeView.rightAnchor),
                visiblePart.topAnchor.constraintEqualToAnchor(composeView.topAnchor),
                visiblePart.bottomAnchor.constraintEqualToAnchor(composeView.bottomAnchor),
            ),
        )
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val (width, height) = bounds.useContents { size.width to size.height }
        visiblePart.frame.useContents {
            val end = origin.x + size.width
            val bottom = origin.y + size.height
            // Compose gives a control that is wholly outside a frame of no size, anywhere.
            val gone = size.width <= 0 || size.height <= 0
            val left = if (origin.x > ROUNDING) origin.x else -ROOM
            val top = if (origin.y > ROUNDING) origin.y else -ROOM
            val right = if (end < width - ROUNDING) end else width + ROOM
            val low = if (bottom < height - ROUNDING) bottom else height + ROOM
            val area = if (gone) CGRectZero.readValue() else CGRectMake(left, top, right - left, low - top)
            clip.setFrame(area)
            // The same origin, so that the control keeps its place.
            clip.setBounds(area)
            clip.clipsToBounds = gone || left >= 0 || top >= 0 || right <= width || low <= height
        }
        // Not the frame, which UIKit does not define while a control is scaled, as glass can be when it is pressed.
        control.setBounds(CGRectMake(0.0, 0.0, width, height))
        control.setCenter(CGPointMake(width / 2, height / 2))
    }
}
