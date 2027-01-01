package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.QuartzCore.CALayer
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.UIView

/** Room for what a control draws outside its frame, such as the glow of pressed glass. Any larger number does as well. */
private const val ROOM = 200.0

/** A visible part longer than this, in points, may fill its scroll area. A shorter one does not: no page has such an area. */
private const val LONG = 100.0

/** Less than a pixel. Compose rounds frames to whole pixels. */
private const val ROUNDING = 0.1

/**
 * Cuts [control] off where its Compose scroll area ends.
 *
 * Compose puts an embedded view in a view of its own that has the frame of the visible part. It clips there, but not for
 * an overlay. Clipping all of it would also cut off what a control draws beside its frame: glass, a shadow, and the sides
 * of a `UISwitch`, which is wider than it says. So this cuts only at a side where a part of the control is hidden,
 * and at the opposite side if the control may fill its scroll area.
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
            val cutsLeft = origin.x > ROUNDING
            val cutsTop = origin.y > ROUNDING
            val cutsRight = end < width - ROUNDING
            val cutsBottom = bottom < height - ROUNDING
            // The other end can be right at the other bar.
            val roomAcross = if ((cutsLeft || cutsRight) && size.width > LONG) 0.0 else ROOM
            val roomAlong = if ((cutsTop || cutsBottom) && size.height > LONG) 0.0 else ROOM
            val left = if (cutsLeft) origin.x else -roomAcross
            val top = if (cutsTop) origin.y else -roomAlong
            val right = if (cutsRight) end else width + roomAcross
            val low = if (cutsBottom) bottom else height + roomAlong
            val area = if (gone) CGRectMake(0.0, 0.0, width, height) else CGRectMake(left, top, right - left, low - top)
            clip.setFrame(area)
            // The same origin, so that the control keeps its place.
            clip.setBounds(area)
            // An empty mask draws nothing. Cutting a control to no size would also hide it from VoiceOver, which moves on to a
            // control before the page has scrolled to it, and would pass over it.
            if (gone != (clip.layer.mask != null)) clip.layer.mask = if (gone) CALayer() else null
            clip.clipsToBounds = !gone && (cutsLeft || cutsTop || cutsRight || cutsBottom)
        }
        // Not the frame, which UIKit does not define while a control is scaled, as glass can be when it is pressed.
        control.setBounds(CGRectMake(0.0, 0.0, width, height))
        control.setCenter(CGPointMake(width / 2, height / 2))
    }
}
