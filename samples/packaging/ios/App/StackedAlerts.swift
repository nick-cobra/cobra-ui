import notify
import PackagingSample
import UIKit

/// Two alerts whose state a UI test changes while both are up. XCTest cancels an open alert before it taps
/// anything outside it, so each change arrives as a system notification instead.
@MainActor
enum StackedAlertsScene {
    static let launchArgument = "--stacked-alerts"

    static func makeController() -> UIViewController {
        let probe = StackedDismissalProbe()
        for name in ["Lower", "Upper"] {
            observe("cobra.sample.open.\(name)") { probe.open.insert(name) }
            observe("cobra.sample.close.\(name)") { probe.open.remove(name) }
        }
        return probe.createScreen(names: ["Lower", "Upper"])
    }

    private static func observe(_ notification: String, change: @escaping () -> Void) {
        var token: Int32 = 0
        notify_register_dispatch(notification, &token, .main) { _ in change() }
    }
}
