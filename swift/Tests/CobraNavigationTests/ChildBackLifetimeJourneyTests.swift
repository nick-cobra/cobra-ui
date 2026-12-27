import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class ChildBackLifetimeJourneyTests: XCTestCase {
    private struct Surface: View {
        let show: Bool
        let request: () -> Bool
        let pop: () -> Void
        var body: some View {
            Color.clear.background {
                if show {
                    CobraChildSystemBackBridge(requestOuterPop: request, onAuthorisedBack: pop)
                        .allowsHitTesting(false)
                }
            }
        }
    }

    private final class Counts {
        var requests = 0
        var pops = 0
    }

    @MainActor
    private final class Fixture {
        let counts = Counts()
        let root = UIViewController()
        let navigation: UINavigationController
        let owner: UIHostingController<Surface>
        let window = UIWindow(frame: UIScreen.main.bounds)

        init() {
            navigation = makeCobraNavigationController(root: root)
            let counts = self.counts
            owner = UIHostingController(rootView: Surface(show: true,
                request: { counts.requests += 1; return false }, pop: { counts.pops += 1 }))
            navigation.setViewControllers([root, owner], animated: false)
            window.rootViewController = navigation
            window.makeKeyAndVisible()
        }

        func removeBridge() {
            owner.rootView = Surface(show: false, request: { false }, pop: {})
            owner.view.setNeedsLayout()
        }

        func close() {
            window.isHidden = true
            window.rootViewController = nil
        }
    }

    func testDismantlingTheOldBridgePreservesAndRunsTheReplacementBackAction() async throws {
        let fixture = Fixture()
        defer { fixture.close() }
        try await ready(fixture)
        let obsolete = UIButton(type: .system,
            primaryAction: try XCTUnwrap(fixture.owner.navigationItem.backAction))
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counts.requests, 1)
        fixture.removeBridge()
        var replacements = 0
        fixture.owner.navigationItem.backAction = UIAction { [weak navigation = fixture.navigation] _ in
            replacements += 1
            navigation?.popViewController(animated: false)
        }
        let replacement = try XCTUnwrap(fixture.owner.navigationItem.backAction)
        fixture.owner.view.layoutIfNeeded()
        try await until { self.bridge(in: fixture.owner) == nil }

        XCTAssertTrue(fixture.owner.navigationItem.backAction === replacement)
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counts.requests, 1)
        XCTAssertEqual(fixture.counts.pops, 0)
        guard let installed = fixture.owner.navigationItem.backAction else {
            return XCTFail("The replacement owner's Back action was removed")
        }
        UIButton(type: .system, primaryAction: installed).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(replacements, 1)
        XCTAssertTrue(fixture.navigation.topViewController === fixture.root)
    }

    func testDismantlingItsOwnActionRemovesItsRecognisersAndRevokesRetainedActions() async throws {
        let fixture = Fixture()
        defer { fixture.close() }
        try await ready(fixture)
        let controller = try XCTUnwrap(bridge(in: fixture.owner))
        let owned = recognisers(in: fixture.navigation, ownedBy: controller)
        XCTAssertFalse(owned.isEmpty)
        let obsolete = UIButton(type: .system,
            primaryAction: try XCTUnwrap(fixture.owner.navigationItem.backAction))
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counts.requests, 1)

        fixture.removeBridge()
        try await until { self.bridge(in: fixture.owner) == nil }

        XCTAssertNil(fixture.owner.navigationItem.backAction)
        XCTAssertTrue(owned.allSatisfy { $0.view == nil })
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counts.requests, 1)
        XCTAssertEqual(fixture.counts.pops, 0)
        XCTAssertTrue(fixture.navigation.topViewController === fixture.owner)
    }

    func testTheBridgeAddsOneGateForTheSystemVersionAndTakesItAway() async throws {
        let fixture = Fixture()
        defer { fixture.close() }
        try await ready(fixture)
        let controller = try XCTUnwrap(bridge(in: fixture.owner))
        let expected: String
        if #available(iOS 26.0, *) { expected = "CobraChildContentPopGate" }
        else { expected = "UIScreenEdgePanGestureRecognizer" }
        XCTAssertEqual(
            recognisers(in: fixture.navigation, ownedBy: controller).map { String(describing: type(of: $0)) },
            [expected]
        )

        fixture.removeBridge()
        try await until { self.bridge(in: fixture.owner) == nil }
        XCTAssertTrue(recognisers(in: fixture.navigation, ownedBy: controller).isEmpty)
    }

    func testRetiredBridgeCannotReinstallWhileNativeDetachmentIsStillPending() async throws {
        let fixture = Fixture()
        defer { fixture.close() }
        try await ready(fixture)
        let controller = try XCTUnwrap(bridge(in: fixture.owner))
        let owned = recognisers(in: fixture.navigation, ownedBy: controller)
        XCTAssertFalse(owned.isEmpty)
        let obsolete = UIButton(type: .system,
            primaryAction: try XCTUnwrap(fixture.owner.navigationItem.backAction))
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counts.requests, 1)

        // Hold native detachment open after SwiftUI's real public teardown boundary.
        controller.viewDidLayoutSubviews()
        CobraChildSystemBackBridge.dismantleUIViewController(controller, coordinator: ())
        XCTAssertTrue(owned.allSatisfy { $0.view == nil })
        var replacements = 0
        fixture.owner.navigationItem.backAction = UIAction { _ in replacements += 1 }
        let replacement = try XCTUnwrap(fixture.owner.navigationItem.backAction)
        try await Task.sleep(nanoseconds: 50_000_000)
        controller.viewDidLayoutSubviews()

        XCTAssertTrue(fixture.owner.navigationItem.backAction === replacement)
        XCTAssertTrue(recognisers(in: fixture.navigation, ownedBy: controller).isEmpty)
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counts.requests, 1)
        XCTAssertEqual(fixture.counts.pops, 0)
        guard let installed = fixture.owner.navigationItem.backAction else {
            return XCTFail("Retired native work removed the replacement Back action")
        }
        UIButton(type: .system, primaryAction: installed).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(replacements, 1)
    }

    private func ready(_ fixture: Fixture) async throws {
        try await until {
            fixture.owner.navigationItem.backAction != nil && self.bridge(in: fixture.owner) != nil
        }
    }

    private func bridge(in controller: UIViewController) -> UIViewController? {
        if String(describing: type(of: controller)).contains("CobraChildSystemBackController") {
            return controller
        }
        return controller.children.compactMap { bridge(in: $0) }.first
    }

    private func recognisers(in navigation: UINavigationController, ownedBy owner: UIViewController)
        -> [UIGestureRecognizer] {
        (navigation.view.gestureRecognizers ?? []).filter { ($0.delegate as AnyObject?) === owner }
    }

    private func until(_ predicate: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(5)
        while !predicate() && Date() < deadline {
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertTrue(predicate(), "The mounted native bridge did not reach the expected state")
    }
}
