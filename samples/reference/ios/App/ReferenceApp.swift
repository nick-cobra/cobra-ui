import ReferenceShared
import UIKit

@main
final class ReferenceApp: UIResponder, UIApplicationDelegate {}

final class ReferenceWindowScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?

    /// The scene holds the state, so a rebuilt root view shows the same step, values and progress.
    let state = ReferenceObservationKt.createReferenceState(
        service: BackgroundSaves(FakeReferenceService(delayMilliseconds: serviceDelayMilliseconds()))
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

/// Asks iOS for time to finish a save after the app leaves the screen.
private final class BackgroundSaves: ReferenceService {
    private let service: any ReferenceService

    init(_ service: any ReferenceService) { self.service = service }

    func signIn(email: String, password: String, completionHandler: @escaping (Account?, (any Error)?) -> Void) {
        service.signIn(email: email, password: password, completionHandler: completionHandler)
    }

    func save(task: TaskItem, completionHandler: @escaping (KotlinBoolean?, (any Error)?) -> Void) {
        var time = UIBackgroundTaskIdentifier.invalid
        func endTime() {
            guard time != .invalid else { return }
            UIApplication.shared.endBackgroundTask(time)
            time = .invalid
        }
        time = UIApplication.shared.beginBackgroundTask(withName: "Save", expirationHandler: endTime)
        service.save(task: task) { isSaved, error in
            completionHandler(isSaved, error)
            // The state takes the result on the main queue first.
            DispatchQueue.main.async {
                CFNotificationCenterPostNotification(
                    CFNotificationCenterGetDarwinNotifyCenter(), saveFinished, nil, nil, true
                )
                endTime()
            }
        }
    }
}

/// A test in another process waits for this to know that a save finished while the app was away.
private let saveFinished = CFNotificationName("cobra.reference.save-finished" as CFString)
