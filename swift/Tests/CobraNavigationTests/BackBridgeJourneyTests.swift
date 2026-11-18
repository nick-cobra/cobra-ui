import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class BackBridgeJourneyTests: XCTestCase {
    private struct Surface: View {
        let scope: Int
        let registry: CobraSystemBackGateRegistry
        let permit: CobraSystemPopPermit
        let request: (String?) -> Bool
        let pop: () -> Void
        let applied: (Int) -> Void

        var body: some View {
            Color.clear
                .background(
                    CobraSystemBackBridge(
                        route: AnyHashable(scope),
                        registry: registry,
                        requestOuterPop: request,
                        systemPopPermit: permit,
                        onAuthorisedBackButtonPop: pop
                    ).allowsHitTesting(false)
                )
                .onAppear { applied(scope) }
                .onChange(of: scope) { value in applied(value) }
        }
    }

    func testReplacingTheHostRegistryRetiresItsSavedActionBeforeConfiguringTheNewEntry() async throws {
        let firstRegistry = CobraSystemBackGateRegistry(
            onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
        )
        let secondRegistry = CobraSystemBackGateRegistry(
            onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
        )
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        let permit = CobraSystemPopPermit()
        var firstRequests = 0
        var secondRequests = 0
        var pops = 0
        var allowSecond = false
        var applied = 0
        let owner = UIHostingController(rootView: Surface(
            scope: 1, registry: firstRegistry, permit: permit,
            request: { _ in firstRequests += 1; return false },
            pop: { pops += 1; navigation.popViewController(animated: false) },
            applied: { applied = $0 }
        ))
        navigation.setViewControllers([root, owner], animated: false)
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil }
        try await until("first bridge installed its actual native action") {
            applied == 1 && owner.navigationItem.backAction != nil
        }
        let obsoleteButton = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        obsoleteButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(firstRequests, 1)
        XCTAssertEqual(pops, 0)
        XCTAssertTrue(navigation.topViewController === owner)

        owner.rootView = Surface(
            scope: 2, registry: secondRegistry, permit: permit,
            request: { _ in secondRequests += 1; return allowSecond },
            pop: { pops += 1; navigation.popViewController(animated: false) },
            applied: { applied = $0 }
        )
        try await until("replacement surface committed") { applied == 2 }
        try await Task.sleep(nanoseconds: 20_000_000)
        let currentButton = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        currentButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(secondRequests, 1, "reach the replacement callback before testing the obsolete action")
        guard secondRequests == 1 else { return }
        XCTAssertEqual(firstRequests, 1)
        XCTAssertTrue(navigation.topViewController === owner)

        allowSecond = true
        obsoleteButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(secondRequests, 1, "a saved old-host action must not invoke the replacement entry's callback")
        XCTAssertEqual(pops, 0, "old-host configuration cannot authorise a new entry's pop")
        XCTAssertTrue(navigation.topViewController === owner, "the exact replacement entry must stay visible")

        currentButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(secondRequests, 2)
        XCTAssertEqual(pops, 1)
        XCTAssertTrue(navigation.topViewController === root, "the current action still returns to its exact root")
    }

    private func until(_ label: String, condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(10)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("Timed out: \(label)")
        throw NSError(domain: "BackBridgeJourney", code: 1, userInfo: [NSLocalizedDescriptionKey: label])
    }
}
