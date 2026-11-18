import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class ChildBackJourneyTests: XCTestCase {
    private struct Surface: View {
        let scope: Int
        let request: () -> Bool
        let pop: () -> Void
        let applied: (Int) -> Void
        var body: some View {
            Color.clear.background(CobraChildSystemBackBridge(
                requestOuterPop: request, onAuthorisedBack: pop
            ).allowsHitTesting(false))
            .onAppear { applied(scope) }
            .onChange(of: scope) { applied($0) }
        }
    }

    func testAChildBackApprovalCannotPopAReplacementConfiguredInsideItsPolicy() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var applied = 0
        var replacementRequests = 0
        var replacementPops = 0
        var obsoletePops = 0
        weak var mounted: UIHostingController<Surface>?
        let owner = UIHostingController(rootView: Surface(scope: 1, request: {
            guard let owner = mounted else { return false }
            owner.rootView = Surface(scope: 2, request: { replacementRequests += 1; return true },
                pop: { replacementPops += 1; navigation.popViewController(animated: false) },
                applied: { applied = $0 })
            owner.view.setNeedsLayout()
            owner.view.layoutIfNeeded()
            return true
        }, pop: { obsoletePops += 1; navigation.popViewController(animated: false) },
        applied: { applied = $0 }))
        mounted = owner
        navigation.setViewControllers([root, owner], animated: false)
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil }
        let deadline = Date().addingTimeInterval(5)
        while (applied != 1 || owner.navigationItem.backAction == nil) && Date() < deadline {
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        let original = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        original.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(applied, 2, "the replacement must actually configure before the old policy returns")
        guard applied == 2 else { return }
        XCTAssertEqual(obsoletePops, 0)
        XCTAssertEqual(replacementRequests, 0)
        XCTAssertEqual(replacementPops, 0, "the original approval cannot pop the replacement child")
        XCTAssertTrue(navigation.topViewController === owner)
        guard navigation.topViewController === owner else { return }
        let current = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        current.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(replacementRequests, 1)
        XCTAssertEqual(replacementPops, 1)
        XCTAssertTrue(navigation.topViewController === root)
    }
}
