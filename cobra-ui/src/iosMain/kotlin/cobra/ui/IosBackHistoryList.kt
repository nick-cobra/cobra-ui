package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIControl
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UINavigationBar
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UITouch
import platform.UIKit.UIView
import platform.UIKit.subviews
import platform.UIKit.superview
import platform.darwin.NSObject

/**
 * Keeps UIKit's list of earlier screens, which opens when Back is held, off a bar whose Back asks the caller.
 * Every row there does the same as a tap on Back, so a row for a step further back does not lead there.
 *
 * UIKit turns the list on again whenever it redraws the button, so it is turned off as each touch starts.
 * UIKit holds the delegate weakly: keep this for as long as the bar. `CobraBackHistoryList` in the Swift
 * package does the same for the two Back bridges.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosBackHistoryList(private val bar: UINavigationBar) :
    NSObject(),
    UIGestureRecognizerDelegateProtocol {

    fun keepOff() {
        val touches = UITapGestureRecognizer(target = null, action = null)
        touches.delegate = this
        touches.cancelsTouchesInView = false
        touches.delaysTouchesEnded = false
        bar.addGestureRecognizer(touches)
    }

    override fun gestureRecognizer(gestureRecognizer: UIGestureRecognizer, shouldReceiveTouch: UITouch): Boolean {
        turnOff(bar)
        return false
    }

    /** A Back button with a `backAction` reports to a view directly inside the bar. Other bar items do not. */
    private fun turnOff(view: UIView) {
        if (view is UIControl && view.allTargets.any { (it as? UIView)?.superview == bar }) {
            view.contextMenuInteractionEnabled = false
        }
        view.subviews.forEach { turnOff(it as UIView) }
    }
}
