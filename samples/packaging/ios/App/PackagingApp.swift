import PackagingSample
import UIKit

@main
final class PackagingApp: UIResponder, UIApplicationDelegate {}

final class PackagingWindowScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private var retireContent: () -> Void = {}

    func sceneDidDisconnect(_ scene: UIScene) { retireContent() }

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: windowScene)
        window.rootViewController = makeRootController()
        window.makeKeyAndVisible()
        self.window = window
    }

    private func makeRootController() -> UIViewController {
        if ProcessInfo.processInfo.arguments.contains(ShellTrialScene.launchArgument) {
            let trial = ShellTrialScene()
            retireContent = trial.retire
            return trial.controller
        }
        if ProcessInfo.processInfo.arguments.contains(StackedAlertsScene.launchArgument) {
            return StackedAlertsScene.makeController()
        }
        if ProcessInfo.processInfo.arguments.contains("--text-field-trial") {
            return TextFieldTrialKt.createTextFieldTrialController(demo: TextFieldTrialDemo())
        }
        if ProcessInfo.processInfo.arguments.contains(GuardedBackScene.launchArgument) {
            let guarded = GuardedBackScene()
            retireContent = guarded.retire
            return guarded.controller
        }
        let content = PackagingScene()
        retireContent = content.retire
        return content.makeShellController()
    }
}
