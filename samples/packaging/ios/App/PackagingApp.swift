import UIKit

@main
final class PackagingApp: UIResponder, UIApplicationDelegate {}

final class PackagingWindowScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    private let content = PackagingScene()

    func sceneDidDisconnect(_ scene: UIScene) { content.retire() }

    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let windowScene = scene as? UIWindowScene else { return }
        let window = UIWindow(windowScene: windowScene)
        window.rootViewController = content.makeShellController()
        window.makeKeyAndVisible()
        self.window = window
    }
}
