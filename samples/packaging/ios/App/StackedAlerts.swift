import notify
import PackagingSample
import UIKit

/// Alerts and sheets whose state a UI test changes while two are up. XCTest cancels an open alert before it taps
/// anything outside it, so each change arrives as a system notification instead.
@MainActor
final class StackedAlertsScene {
    static let launchArgument = "--stacked-alerts"

    let controller: UIViewController
    private let probe = StackedDismissalProbe()
    private var tokens: [Int32] = []

    init() {
        let names = ["Lower", "Upper", "Sheet", "Over", "Flow"]
        controller = probe.createScreen(names: names)
        let probe = probe
        Self.countRequests(in: probe)
        for name in names {
            observe("cobra.sample.open.\(name)") { probe.open.insert(name) }
            observe("cobra.sample.close.\(name)") { probe.open.remove(name) }
        }
    }

    /// The system keeps the handlers, and with them the probe, until their tokens are cancelled.
    func retire() {
        tokens.forEach { notify_cancel($0) }
        tokens.removeAll()
        // Unless a newer scene counts by now.
        if UIViewController.countingProbe === probe { UIViewController.countingProbe = nil }
    }

    /// Puts a method in front of UIKit's own, so that a request which UIKit refuses or ends at once counts as well.
    private static func countRequests(in probe: StackedDismissalProbe) {
        UIViewController.countingProbe = probe
        guard !UIViewController.countsRequests,
            let original = class_getInstanceMethod(UIViewController.self, #selector(UIViewController.present(_:animated:completion:))),
            let counting = class_getInstanceMethod(UIViewController.self, #selector(UIViewController.countAndPresent(_:animated:completion:)))
        else { return }
        method_exchangeImplementations(original, counting)
        UIViewController.countsRequests = true
    }

    private func observe(_ notification: String, change: @escaping () -> Void) {
        var token: Int32 = 0
        notify_register_dispatch(notification, &token, .main) { _ in change() }
        tokens.append(token)
    }
}

private extension UIViewController {
    static weak var countingProbe: StackedDismissalProbe?
    static var countsRequests = false

    @objc func countAndPresent(_ controller: UIViewController, animated: Bool, completion: (() -> Void)?) {
        Self.countingProbe?.requests += 1
        countAndPresent(controller, animated: animated, completion: completion) // UIKit's own, once exchanged.
    }
}
