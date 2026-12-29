@testable import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class ChildBackPassCostJourneyTests: XCTestCase {
    private struct Surface: View {
        let token: Int
        let request: () -> Bool
        let pop: () -> Void
        let classifies: (UIGestureRecognizer) -> Bool
        var body: some View {
            Color.clear.background {
                CobraChildSystemBackBridge(requestOuterPop: request, onAuthorisedBack: pop,
                    isContentBackGesture: classifies)
                    .allowsHitTesting(false)
            }
        }
    }

    private final class Counters {
        var requests = 0
        var classifications = 0
        var authorisedPops = 0
        var authorise = false
    }

    /// A fresh context object per `show`, so SwiftUI cannot dedupe a new root view
    /// whose closures compare equal to the previous assignment's.
    private final class TokenContext {
        let token: Int
        init(_ token: Int) { self.token = token }
    }

    /// Records every failure dependency the bridge attaches, so a test can observe the
    /// walk's effect that `require(toFail:)` otherwise hides inside UIKit.
    @MainActor
    private final class RecordingEdgeRecogniser: UIScreenEdgePanGestureRecognizer {
        private(set) var recordedRequirements: [UIGestureRecognizer] = []
        override func require(toFail otherFailGestureRecognizer: UIGestureRecognizer) {
            recordedRequirements.append(otherFailGestureRecognizer)
            super.require(toFail: otherFailGestureRecognizer)
        }
    }

    /// Counts writes to the native `backAction`, which final identity alone cannot
    /// distinguish from reassigning the same action instance.
    @MainActor
    private final class WriteCountingNavigationItem: UINavigationItem {
        private(set) var backActionWrites = 0
        override var backAction: UIAction? {
            didSet { backActionWrites += 1 }
        }
    }

    @MainActor
    private final class CountingOwner: UIHostingController<Surface> {
        let countingItem = WriteCountingNavigationItem()
        override var navigationItem: UINavigationItem { countingItem }
    }

    @MainActor
    private final class Fixture {
        let counters = Counters()
        let root = UIViewController()
        let navigation: UINavigationController
        let owner: CountingOwner
        let window = UIWindow(frame: UIScreen.main.bounds)

        init() {
            navigation = makeCobraNavigationController(root: root)
            let counters = self.counters
            owner = CountingOwner(rootView: Surface(token: 0,
                request: { counters.requests += 1; return counters.authorise },
                pop: { counters.authorisedPops += 1 },
                classifies: { recogniser in
                    counters.classifications += 1
                    return recogniser is RecordingEdgeRecogniser
                }))
            navigation.setViewControllers([root, owner], animated: false)
        }

        func present() {
            window.rootViewController = navigation
            window.makeKeyAndVisible()
        }

        func show(token: Int) {
            let counters = self.counters
            let context = TokenContext(token)
            owner.rootView = Surface(token: token,
                request: { [context] in _ = context; counters.requests += 1; return counters.authorise },
                pop: { [context] in _ = context; counters.authorisedPops += 1 },
                classifies: { [context] recogniser in
                    _ = context
                    counters.classifications += 1
                    return recogniser is RecordingEdgeRecogniser
                })
        }

        func close() {
            window.isHidden = true
            window.rootViewController = nil
        }
    }

    func testRepeatedUpdatePassesOverTheSameOwnerWriteBackActionOnceAndStopRewalkingTheHierarchy() async throws {
        let fixture = Fixture()
        defer { fixture.close() }
        fixture.present()
        try await drainQueuedRefresh(fixture)
        let firstAction = try XCTUnwrap(fixture.owner.navigationItem.backAction,
            "The bridge never installed its back action")
        let bridge = try XCTUnwrap(bridge(in: fixture.owner))
        let classificationsAtRest = fixture.counters.classifications
        let writesAtRest = fixture.owner.countingItem.backActionWrites

        bridge.viewDidLayoutSubviews()
        bridge.viewDidLayoutSubviews()
        bridge.viewDidLayoutSubviews()
        fixture.owner.view.setNeedsLayout()
        fixture.owner.view.layoutIfNeeded()
        try await drainQueuedRefresh(fixture)

        XCTAssertTrue(fixture.owner.navigationItem.backAction === firstAction,
            "A later pass over the same owner replaced the installed back action")
        XCTAssertEqual(fixture.counters.classifications, classificationsAtRest,
            "Update passes that changed nothing re-walked the recogniser hierarchy")
        XCTAssertEqual(fixture.owner.countingItem.backActionWrites, writesAtRest,
            "A layout-only pass rewrote navigationItem.backAction")
    }

    func testFirstInstallWritesItsActionAndRoutesItToOnAuthorisedBack() async throws {
        let fixture = Fixture()
        defer { fixture.close() }
        XCTAssertNil(fixture.owner.navigationItem.backAction,
            "Fixture precondition: the owner starts without an installed back action before the bridge attaches")
        fixture.present()
        try await drainQueuedRefresh(fixture)
        let installed = try XCTUnwrap(fixture.owner.navigationItem.backAction,
            "The first install with a nil action on both sides did not write one")
        fixture.counters.authorise = true
        let invoker = UIButton(type: .system, primaryAction: installed)
        invoker.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(fixture.counters.requests, 1,
            "The installed action did not route its invocation to the outer-pop permission request")
        XCTAssertEqual(fixture.counters.authorisedPops, 1,
            "The installed action did not route its authorised invocation to onAuthorisedBack")
    }

    func testRecognisersAddedAfterInstallStillAcquireTheGateAndLaterPassesStayIdle() async throws {
        guard #available(iOS 26.0, *) else {
            throw XCTSkip("The iOS 26 content gate does not exist on this runtime")
        }
        let fixture = Fixture()
        defer { fixture.close() }
        fixture.present()
        try await drainQueuedRefresh(fixture)
        let writesAtRest = fixture.owner.countingItem.backActionWrites
        let late = RecordingEdgeRecogniser()
        late.edges = .left
        let container = UIView()
        container.addGestureRecognizer(late)
        fixture.navigation.view.addSubview(container)

        let contentGate = try XCTUnwrap(fixture.navigation.view.gestureRecognizers?
            .compactMap { $0 as? CobraChildContentPopGate }.first,
            "The iOS 26 content gate is not attached to the navigation view")
        contentGate.prepare()
        try await drainQueuedRefresh(fixture)
        XCTAssertFalse(late.recordedRequirements.isEmpty,
            "The recogniser added after install never acquired a failure dependency")
        XCTAssertTrue(late.recordedRequirements.contains { $0 === contentGate },
            "The late recogniser's dependency did not target the iOS 26 content gate")
        XCTAssertEqual(fixture.owner.countingItem.backActionWrites, writesAtRest,
            "Discovering a late recogniser rewrote navigationItem.backAction")

        // One walk's cost, measured through the prepare pass that queues nothing.
        let baselineAfterPrepare = fixture.counters.classifications
        contentGate.prepare()
        try await drainQueuedRefresh(fixture)
        let walkCost = fixture.counters.classifications - baselineAfterPrepare
        XCTAssertGreaterThan(walkCost, 0, "The prepare pass stopped walking the hierarchy")

        // SwiftUI's first update after the prepare sequence can commit twice; each
        // commit is a legitimate configure pass that walks once, so the per-change
        // walk budget is asserted on the later changes, which commit exactly once.
        fixture.show(token: 1)
        try await drainQueuedRefresh(fixture)
        XCTAssertEqual(fixture.owner.countingItem.backActionWrites, writesAtRest,
            "A configuration change rewrote navigationItem.backAction")

        for token in 2...5 {
            let before = fixture.counters.classifications
            fixture.show(token: token)
            try await drainQueuedRefresh(fixture)
            XCTAssertEqual(fixture.counters.classifications - before, walkCost,
                "A configuration change walked the hierarchy more than once")
            XCTAssertEqual(fixture.owner.countingItem.backActionWrites, writesAtRest,
                "A configuration change rewrote navigationItem.backAction")
        }
    }

    func testPansInThePageWaitForTheSystemEdgeSwipeAndLayoutPassesAddNothing() async throws {
        guard #available(iOS 26.0, *) else {
            throw XCTSkip("The iOS 26 content gate does not exist on this runtime")
        }
        let fixture = Fixture()
        defer { fixture.close() }
        fixture.present()
        try await drainQueuedRefresh(fixture)
        let pan = RecordingEdgeRecogniser()
        fixture.owner.view.addGestureRecognizer(pan)
        let contentGate = try XCTUnwrap(fixture.navigation.view.gestureRecognizers?
            .compactMap { $0 as? CobraChildContentPopGate }.first)
        contentGate.prepare()
        let systemEdgePop = try XCTUnwrap(fixture.navigation.interactivePopGestureRecognizer)
        XCTAssertTrue(pan.recordedRequirements.contains { $0 === systemEdgePop })

        try await drainQueuedRefresh(fixture)
        let requirementsAtRest = pan.recordedRequirements.count
        let bridge = try XCTUnwrap(bridge(in: fixture.owner))
        bridge.viewDidLayoutSubviews()
        bridge.viewDidLayoutSubviews()
        try await drainQueuedRefresh(fixture)
        XCTAssertEqual(pan.recordedRequirements.count, requirementsAtRest)
    }

    private func drainQueuedRefresh(_ fixture: Fixture) async throws {
        var settled = -1
        for _ in 0..<20 where settled != fixture.counters.classifications {
            settled = fixture.counters.classifications
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTAssertEqual(fixture.counters.classifications, settled,
            "Walks kept running while nothing changed")
    }

    private func bridge(in controller: UIViewController) -> UIViewController? {
        if String(describing: type(of: controller)).contains("CobraChildSystemBackController") {
            return controller
        }
        return controller.children.compactMap { bridge(in: $0) }.first
    }
}
