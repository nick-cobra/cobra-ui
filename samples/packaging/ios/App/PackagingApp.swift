import PackagingSample
import UIKit

@main
final class PackagingApp: UIResponder, UIApplicationDelegate {
    /// An iPhone turns only the page for sheets with the height of their content.
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        let isPhone = UIDevice.current.userInterfaceIdiom == .phone
        return isPhone && !ProcessInfo.processInfo.arguments.contains("--content-height") ? .portrait : .allButUpsideDown
    }
}

final class PackagingWindowScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private var retireContent: () -> Void = {}

    func sceneDidDisconnect(_ scene: UIScene) { retireContent() }

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: windowScene)
        if ProcessInfo.processInfo.arguments.contains("--narrow-window") {
            let scene = windowScene.coordinateSpace.bounds
            window.frame = CGRect(x: scene.midX - 160, y: scene.minY, width: 320, height: scene.height)
        }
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
            let stacked = StackedAlertsScene()
            retireContent = stacked.retire
            return stacked.controller
        }
        if ProcessInfo.processInfo.arguments.contains(GuardedBackScene.launchArgument) {
            let guarded = GuardedBackScene()
            retireContent = guarded.retire
            return guarded.controller
        }
        let arguments = ProcessInfo.processInfo.arguments
        if arguments.contains("--controls-under-bars") {
            return ControlsUnderBarsKt.createControlsUnderBars(
                scrolledBy: Int32(UserDefaults.standard.integer(forKey: "scrolled-by"))
            )
        }
        if arguments.contains("--full-screen-flow") {
            return makeFullScreenFlow()
        }
        if let first = arguments.firstIndex(of: "--content-height") {
            let page = ContentHeightPage(
                component: arguments[first + 1], content: arguments[first + 2], large: arguments.contains("--large")
            )
            if arguments.contains("--close") { page.closeTitle = "Close" }
            return page.createScreen()
        }
        if let page = arguments.firstIndex(of: "--themed-sheet") {
            // The window's traits change as they do when the system goes dark.
            return ThemedSheetPageKt.createThemedSheetPage(
                surface: arguments[page + 1], theme: arguments[page + 2], repeatsTheme: arguments.contains("--repeats-theme")
            ) { [weak self] in
                guard let window = self?.window else { return }
                window.overrideUserInterfaceStyle = window.traitCollection.userInterfaceStyle == .dark ? .light : .dark
            }
        }
        if let form = arguments.firstIndex(of: "--keyboard-form") {
            return KeyboardFormsKt.createKeyboardForm(
                container: arguments[form + 1],
                medium: arguments.contains("--medium"),
                tall: arguments.contains("--tall")
            )
        }
        if ProcessInfo.processInfo.arguments.contains(GuardedSwipeScene.launchArgument) {
            let guarded = GuardedSwipeScene()
            retireContent = guarded.retire
            return guarded.controller
        }
        if ProcessInfo.processInfo.arguments.contains(QuickBackScene.launchArgument) {
            let quick = QuickBackScene()
            retireContent = quick.retire
            return quick.controller
        }
        if ProcessInfo.processInfo.arguments.contains(ListDetailScene.launchArgument) {
            let recipes = ListDetailScene()
            retireContent = recipes.retire
            return recipes.controller
        }
        if ProcessInfo.processInfo.arguments.contains("--text-field-trial") {
            return TextFieldTrialKt.createTextFieldTrialController(demo: TextFieldTrialDemo())
        }
        let content = PackagingScene()
        retireContent = content.retire
        return content.makeShellController()
    }
}
