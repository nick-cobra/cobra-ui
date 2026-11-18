import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class ExitPrecedenceJourneyTests: XCTestCase {
    func testTheRealNativeBackActionConsumesTheChildThenHonoursRefusalAndReturnsTheResultToItsExactRoot() async throws {
        let root = UIViewController()
        let label = UILabel()
        label.text = "Sketch onboarding"
        root.view.addSubview(label)
        let otherTask = UILabel()
        otherTask.text = "Review example screens"
        root.view.addSubview(otherTask)
        let navigation = makeCobraNavigationController(root: root)
        let identity = CobraNavigationHostIdentity(context: "workspace", mount: "phone", tab: "tasks")
        let source = CobraNavigationEntryAddress(host: identity, entryID: "task-a")
        let permit = CobraSystemPopPermit()
        let registry = CobraSystemBackGateRegistry(onReleaseDeferredResponse: { _, _ in },
                                                     onCancelDeferredResponse: { _, _ in })
        var childOpen = true
        var refused = false
        var childExits = 0
        var refusals = 0
        var results = 0
        var outcomes: [CobraNavigationOutcome] = []
        var host: CobraNavigationHost!
        weak var currentHost: CobraNavigationHost?
        host = CobraNavigationHost(
            identity: identity, navigationController: navigation,
            rootEntry: CobraNavigationEntry(id: "tasks", destination: "list", parentID: nil),
            makeController: { _ in
                UIHostingController(rootView: Color.clear.background(CobraSystemBackBridge(
                    route: AnyHashable(source), registry: registry,
                    requestOuterPop: { _ in
                        if childOpen { childExits += 1; childOpen = false; return false }
                        if refused { refusals += 1; return false }
                        return true
                    }, systemPopPermit: permit,
                    onAuthorisedBackButtonPop: {
                        currentHost?.execute(CobraNavigationRequest(
                            identity: CobraNavigationRequestIdentity(source: source, operationID: "return"),
                            operation: .pop(parentID: "tasks")
                        ), animated: false)
                    }
                ).allowsHitTesting(false)))
            }, onOutcome: { outcome in
                outcomes.append(outcome)
                if case .committed(let request, let visible) = outcome,
                   request.source == source, visible.entryID == "tasks" {
                    label.text = "Reviewed onboarding"
                    results += 1
                }
            }
        )
        currentHost = host
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        defer { host.retire(); registry.retire(); window.isHidden = true; window.rootViewController = nil }
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: "tasks"), operationID: "open"
            ), operation: .push(CobraNavigationEntry(id: "task-a", destination: "detail", parentID: "tasks"))
        ), animated: false)
        try await waitForSettlement {
            outcomes.count == 2 && navigation.topViewController?.navigationItem.backAction != nil
        }
        let owner = try XCTUnwrap(navigation.topViewController)
        let button = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        outcomes.removeAll()
        button.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(childExits, 1)
        XCTAssertTrue(outcomes.isEmpty)
        XCTAssertTrue(navigation.topViewController === owner)
        refused = true
        button.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(refusals, 1)
        XCTAssertTrue(outcomes.isEmpty)
        XCTAssertEqual(results, 0)
        XCTAssertEqual(label.text, "Sketch onboarding")
        XCTAssertTrue(navigation.topViewController === owner)
        refused = false
        button.sendActions(for: .primaryActionTriggered)
        try await waitForSettlement { outcomes.count == 2 }
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(results, 1)
        XCTAssertEqual(label.text, "Reviewed onboarding")
        XCTAssertEqual(otherTask.text, "Review example screens")
        XCTAssertEqual(outcomes.count, 2)
    }
    private func waitForSettlement(_ condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(5)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("The actual native receiving owner did not settle")
        throw NSError(domain: "ExitPrecedenceJourney", code: 1)
    }

}
