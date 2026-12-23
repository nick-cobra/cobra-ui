import UIKit

/// Holding Back opens UIKit's list of earlier screens, and choosing one leaves without running `backAction`.
/// UIKit turns the list on again whenever it redraws the button, so this turns it off as each touch starts.
/// Replacing the screen below's `backBarButtonItem` would also remove the list, but before iOS 26 that loses
/// the short title UIKit chooses when a long one does not fit.
@MainActor
final class CobraBackHistoryList: NSObject, UIGestureRecognizerDelegate {
    private let turnedOff = NSHashTable<UIControl>.weakObjects()
    private var touches: UIGestureRecognizer?
    private var isGuarded: () -> Bool = { false }

    /// Keeps the list off for touches that start while `isGuarded` is true.
    func keepOff(in bar: UINavigationBar, while isGuarded: @escaping () -> Bool) {
        self.isGuarded = isGuarded
        guard touches?.view !== bar else { return }
        stop()
        self.isGuarded = isGuarded
        let touches = UITapGestureRecognizer()
        touches.delegate = self
        // UIKit holds the delegate weakly. Without it, this must not take a touch from the bar's buttons.
        touches.cancelsTouchesInView = false
        touches.delaysTouchesEnded = false
        bar.addGestureRecognizer(touches)
        self.touches = touches
    }

    /// Gives back the lists this object turned off.
    func stop() {
        isGuarded = { false }
        if let touches { touches.view?.removeGestureRecognizer(touches) }
        touches = nil
        for button in turnedOff.allObjects { button.isContextMenuInteractionEnabled = true }
        turnedOff.removeAllObjects()
    }

    /// UIKit asks this about every touch in the bar before the touch reaches the Back button.
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        if isGuarded(), let bar = gestureRecognizer.view {
            for button in backButtons(in: bar) where button.isContextMenuInteractionEnabled {
                button.isContextMenuInteractionEnabled = false
                turnedOff.add(button)
            }
        }
        return false
    }

    /// A Back button with a `backAction` is a control of UIKit's own that reports to a UIKit view directly inside
    /// the bar. The app's bar items report elsewhere. A control in a view that the app itself puts on the bar is a
    /// `UIButton` or of the app's own class: UIKit's other public controls cannot have a menu.
    /// If UIKit changes that, none is found and holding Back only keeps its list.
    private func backButtons(in bar: UIView) -> [UIControl] {
        var found: [UIControl] = []
        var pendingViews = bar.subviews
        while let view = pendingViews.popLast() {
            pendingViews.append(contentsOf: view.subviews)
            if let button = view as? UIControl, !(button is UIButton), isFromUIKit(button),
               button.allTargets.contains(where: { isUIKitView($0.base, in: bar) }) {
                found.append(button)
            }
        }
        return found
    }

    private func isUIKitView(_ target: Any, in bar: UIView) -> Bool {
        guard let view = target as? UIView, view.superview === bar else { return false }
        return isFromUIKit(view)
    }

    private func isFromUIKit(_ view: UIView) -> Bool {
        Bundle(for: type(of: view)) == Bundle(for: UINavigationBar.self)
    }
}
