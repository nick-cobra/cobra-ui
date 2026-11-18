import UIKit
import XCTest
@testable import CobraNavigation

@MainActor
final class ContentHostTests: XCTestCase {
    func testPushAndBackRetainTheExactRootController() {
        let root = UIViewController()
        let detail = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.loadViewIfNeeded()

        navigation.pushViewController(detail, animated: false)
        XCTAssertTrue(navigation.topViewController === detail)
        XCTAssertTrue(navigation.popViewController(animated: false) === detail)
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertNil(navigation.popViewController(animated: false))
    }
}
