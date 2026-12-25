import ReferenceShared
import UIKit

@main
final class ReferenceApp: UIResponder, UIApplicationDelegate {}

final class ReferenceWindowScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    /// The scene holds the state, so a rebuilt root view shows the same step, values and progress.
    let state = ReferenceObservationKt.createReferenceState(
        service: FakeReferenceService(delayMilliseconds: serviceDelayMilliseconds())
    )

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: windowScene)
        window.overrideUserInterfaceStyle = appearance()
        window.rootViewController = makeReferenceRootController(state: state)
        window.makeKeyAndVisible()
        self.window = window
    }
}

/// Launch with `-Appearance dark` or `-Appearance light` to keep that appearance. Otherwise the app follows the system.
private func appearance() -> UIUserInterfaceStyle {
    switch UserDefaults.standard.string(forKey: "Appearance") {
    case "dark": .dark
    case "light": .light
    default: .unspecified
    }
}

/// Launch with `-ServiceDelayMilliseconds 5000` to look at a running sign-in or save for longer.
private func serviceDelayMilliseconds() -> Int64 {
    let requested = UserDefaults.standard.integer(forKey: "ServiceDelayMilliseconds")
    return requested > 0 ? Int64(requested) : FakeReferenceService.companion.DEFAULT_DELAY_MILLISECONDS
}
