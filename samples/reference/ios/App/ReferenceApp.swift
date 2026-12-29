import ReferenceShared
import SwiftUI

@main
struct ReferenceApp: App {
    /// The app holds the state, so a rebuilt root view shows the same tasks, typed values and progress.
    private let state = ReferenceObservationKt.createReferenceState(
        service: BackgroundSaves(FakeReferenceService(delayMilliseconds: serviceDelayMilliseconds()))
    )

    var body: some Scene {
        WindowGroup { ReferenceRootView(state: state).preferredColorScheme(appearance()) }
    }
}

/// Launch with `-Appearance dark` or `-Appearance light` to keep that appearance. Otherwise the app follows the system.
private func appearance() -> ColorScheme? {
    switch UserDefaults.standard.string(forKey: "Appearance") {
    case "dark": .dark
    case "light": .light
    default: nil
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
