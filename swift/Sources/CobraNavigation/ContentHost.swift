import UIKit

/// The returned native controller is the sole stack owner; callers use its native operations.
@MainActor
public func makeCobraNavigationController(root: UIViewController) -> UINavigationController {
    UINavigationController(rootViewController: root)
}
