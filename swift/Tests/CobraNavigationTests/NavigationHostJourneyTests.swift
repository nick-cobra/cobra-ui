@testable import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class NavigationHostJourneyTests: XCTestCase {
    private let identity = CobraNavigationHostIdentity(context: "workspace", mount: "phone", tab: "tasks")
    private let rootEntry = CobraNavigationEntry(id: "list", destination: "list", parentID: nil)
    private let detail = CobraNavigationEntry(id: "task-a", destination: "detail", parentID: "list")
    private var operation = 0

    private func request(_ source: String, _ operation: CobraNavigationOperation) -> CobraNavigationRequest {
        self.operation += 1
        return CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: source),
                operationID: "request-\(self.operation)"
            ), operation: operation
        )
    }

    func testReplacingHistoryKeepsItsRootAndOnlyCommitsTheNewReceivingEntry() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { entry in let value = UIViewController(); value.title = entry.id; return value },
            onOutcome: { outcomes.append($0) })
        let window = show(navigation)
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }
        let firstPush = request("list", .push(detail))
        host.execute(firstPush, animated: false)
        try await until { outcomes.last == .committed(firstPush.identity, visible: self.address("task-a")) }
        let child = CobraNavigationEntry(id: "child", destination: "child", parentID: "task-a")
        let secondPush = request("task-a", .push(child))
        host.execute(secondPush, animated: false)
        try await until { outcomes.last == .committed(secondPush.identity, visible: self.address("child")) }
        let formerControllers = navigation.viewControllers
        outcomes.removeAll()

        let wrong = request("child", .replaceAboveRoot(CobraNavigationEntry(id: "wrong", destination: "detail", parentID: "task-a")))
        host.execute(wrong, animated: false)
        XCTAssertEqual(outcomes, [.rejected(wrong.identity)])
        XCTAssertTrue(navigation.topViewController === formerControllers.last)
        outcomes.removeAll()

        let entry = CobraNavigationEntry(id: "new-task", destination: "detail", parentID: "list")
        let foreign = UIViewController()
        navigation.setViewControllers([root, foreign] + Array(formerControllers.dropFirst()), animated: false)
        let refused = request("child", .replaceAboveRoot(entry))
        host.execute(refused, animated: false)
        XCTAssertEqual(outcomes, [.rejected(refused.identity)], "a reset cannot prune another owner's controller")
        XCTAssertTrue(navigation.viewControllers[1] === foreign)
        navigation.setViewControllers(formerControllers, animated: false)
        outcomes.removeAll()
        let replacement = request("child", .replaceAboveRoot(entry))
        host.execute(replacement, animated: false)
        try await until { outcomes.last == .committed(replacement.identity, visible: self.address("new-task")) }
        XCTAssertEqual(outcomes, [.accepted(replacement.identity), .committed(replacement.identity, visible: address("new-task"))])
        XCTAssertEqual(navigation.viewControllers.count, 2)
        XCTAssertTrue(navigation.viewControllers.first === root)
        XCTAssertEqual(navigation.topViewController?.title, "new-task")
        XCTAssertTrue(navigation.delegate === host)

        let stale = request("child", .pop(parentID: "task-a"))
        host.execute(stale, animated: false)
        XCTAssertEqual(outcomes.last, .rejected(stale.identity))
        XCTAssertEqual(navigation.viewControllers.count, 2)
        let back = request("new-task", .pop(parentID: "list"))
        host.execute(back, animated: false)
        try await until { outcomes.last == .committed(back.identity, visible: self.address("list")) }
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(navigation.viewControllers.count, 1)
    }

    /// Without a window UIKit reports no page, so the test decides when each one is shown.
    func testARequestStartedInsideALayoutChangeEndsOnlyWhenItsPageIsShown() async throws {
        let navigation = ReportingNavigationController(rootViewController: UIViewController())
        let child = CobraNavigationEntry(id: "child", destination: "child", parentID: "task-a")
        let first = request("list", .push(detail)), second = request("task-a", .push(child))
        var outcomes: [CobraNavigationOutcome] = []
        var host: CobraNavigationHost!
        host = CobraNavigationHost(identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() },
            onOutcome: {
                outcomes.append($0)
                if case .committed(first.identity, _) = $0 { host.execute(second) }
            })
        defer { host.retire() }
        host.execute(first)
        navigation.reportsNewStack = true
        host.releaseRoot(leaving: UIViewController())
        let begun: [CobraNavigationOutcome] = [
            .accepted(first.identity), .committed(first.identity, visible: address("task-a")), .accepted(second.identity)
        ]
        XCTAssertEqual(outcomes, begun)
        try await Task.sleep(nanoseconds: 100_000_000)
        XCTAssertEqual(outcomes, begun, "its page is not shown yet")
        navigation.report()
        XCTAssertEqual(outcomes, begun + [.committed(second.identity, visible: address("child"))])
    }

    func testExistingSwiftUIStackRetainsOpaqueEntriesAcrossUpdatesAndUnmanagedRoutes() async throws {
        let state = ExistingStackState()
        let owner = UIHostingController(rootView: ExistingStackSurface(state: state))
        let window = show(owner)
        defer { window.isHidden = true; window.rootViewController = nil }
        try await until { state.root.navigationController != nil }
        let navigation = try XCTUnwrap(state.root.navigationController)
        XCTAssertEqual(navigation.viewControllers.count, 1)
        let exactRoot = try XCTUnwrap(navigation.topViewController)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { outcomes.append($0) }
        )
        defer { host.retire() }
        let push = request("list", .push(detail))
        host.execute(push, animated: false)
        try await until { outcomes.last == .committed(push.identity, visible: self.address("task-a")) }
        let exactDetail = try XCTUnwrap(navigation.topViewController)
        state.revision = 1
        try await until { state.renderedRevision == 1 }
        XCTAssertTrue(navigation.topViewController === exactDetail,
                      "a SwiftUI body update cannot remove the opaque native entry")
        XCTAssertTrue(navigation.delegate === host)
        state.selectedTab = 1
        try await until { state.renderedTab == 1 }
        state.selectedTab = 0
        try await until { state.renderedTab == 0 }
        XCTAssertTrue(navigation.topViewController === exactDetail,
                      "switching a retained tab cannot discard its opaque native stack")
        XCTAssertTrue(navigation.delegate === host)

        let child = CobraNavigationEntry(id: "child", destination: "child", parentID: "task-a")
        let childPush = request("task-a", .push(child))
        host.execute(childPush, animated: false)
        try await until { outcomes.last == .committed(childPush.identity, visible: self.address("child")) }
        let childPop = request("child", .pop(parentID: "task-a"))
        host.execute(childPop, animated: false)
        try await until { outcomes.last == .committed(childPop.identity, visible: self.address("task-a")) }
        XCTAssertTrue(navigation.topViewController === exactDetail)
        let pop = request("task-a", .pop(parentID: "list"))
        host.execute(pop, animated: false)
        try await until { outcomes.last == .committed(pop.identity, visible: self.address("list")) }
        XCTAssertTrue(navigation.topViewController === exactRoot)
        host.retire()

        state.path.append(42)
        try await until { navigation.viewControllers.count == 2 && navigation.topViewController !== exactRoot }
        state.path.removeLast()
        try await until { navigation.viewControllers.count == 1 && navigation.topViewController === exactRoot }
        XCTAssertTrue(state.root.navigationController === navigation)
        let late = request("list", .push(detail))
        host.execute(late, animated: false)
        XCTAssertEqual(outcomes.last, .rejected(late.identity))
        XCTAssertTrue(navigation.topViewController === exactRoot)
    }

    func testPushReplacePopReturnToTheirExactNativeReceivingOwner() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { entry in let value = UIViewController(); value.title = entry.id; return value },
            onOutcome: { outcomes.append($0) }
        )
        let window = show(navigation)
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }
        let push = request("list", .push(detail))
        host.execute(push, animated: false)
        try await until { outcomes.count == 2 }
        XCTAssertEqual(outcomes, [.accepted(push.identity), .committed(push.identity, visible: address("task-a"))])
        let detailController = try XCTUnwrap(navigation.topViewController)
        XCTAssertFalse(detailController === root)
        XCTAssertEqual(detailController.title, "task-a")

        let replacement = CobraNavigationEntry(id: "task-b", destination: "detail", parentID: "list")
        let replace = request("task-a", .replace(replacement))
        host.execute(replace, animated: false)
        try await until { outcomes.count == 4 }
        XCTAssertEqual(outcomes.last, .committed(replace.identity, visible: address("task-b")))
        XCTAssertEqual(navigation.viewControllers.count, 2)
        XCTAssertFalse(navigation.topViewController === detailController)
        let pop = request("task-b", .pop(parentID: "list"))
        host.execute(pop, animated: false)
        try await until { outcomes.count == 6 }
        XCTAssertEqual(outcomes.last, .committed(pop.identity, visible: address("list")))
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(navigation.viewControllers.count, 1)
    }

    func testCompletedRequestAndPoppedEntryIDCannotBeReplayedOnTheSameHost() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { entry in let value = UIViewController(); value.title = entry.id; return value },
            onOutcome: { outcomes.append($0) }
        )
        let window = show(navigation)
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }

        let push = request("list", .push(detail))
        host.execute(push, animated: false)
        try await until { outcomes.last == .committed(push.identity, visible: self.address("task-a")) }

        let pop = request("task-a", .pop(parentID: "list"))
        host.execute(pop, animated: false)
        try await until { outcomes.last == .committed(pop.identity, visible: self.address("list")) }
        XCTAssertTrue(navigation.topViewController === root)

        outcomes.removeAll()
        host.execute(push, animated: false)
        XCTAssertEqual(outcomes, [.rejected(push.identity)], "a completed request identity must not replay")
        XCTAssertTrue(navigation.topViewController === root)

        let reusedEntry = request("list", .push(detail))
        host.execute(reusedEntry, animated: false)
        XCTAssertEqual(outcomes.last, .rejected(reusedEntry.identity), "a popped entry ID must not be reused")
        XCTAssertTrue(navigation.topViewController === root)
    }

    func testRetirementReturnsOnlyItsManagedEntriesToTheirExactRoot() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { outcomes.append($0) }
        )
        let window = show(navigation)
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }
        let push = request("list", .push(detail))
        host.execute(push, animated: false)
        try await until { outcomes.count == 2 }
        let child = CobraNavigationEntry(id: "child", destination: "child", parentID: "task-a")
        host.execute(request("task-a", .push(child)), animated: false)
        try await until { outcomes.count == 4 }
        host.retireReturningToRoot()
        XCTAssertEqual(navigation.viewControllers.count, 1)
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(outcomes.count, 4, "context teardown is not a committed feature result")
        let late = request("list", .push(detail))
        host.execute(late, animated: false)
        XCTAssertEqual(outcomes.last, .rejected(late.identity))

        let replacement = CobraNavigationHost(
            identity: CobraNavigationHostIdentity(context: "new-context", mount: "new-mount"),
            navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { _ in }
        )
        defer { replacement.retire() }
        replacement.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: try XCTUnwrap(replacement.visibleEntry), operationID: "replacement"
            ), operation: .push(detail)
        ), animated: false)
        try await until { navigation.viewControllers.count == 2 }
        let replacementController = navigation.topViewController
        host.retireReturningToRoot()
        XCTAssertTrue(navigation.topViewController === replacementController,
                      "a retired owner cannot remove a replacement mount's entries")
    }

    func testRetirementDoesNotRemoveAnUnmanagedControllerAboveItsEntries() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { outcomes.append($0) }
        )
        let window = show(navigation)
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }
        host.execute(request("list", .push(detail)), animated: false)
        try await until { outcomes.count == 2 }
        let unmanaged = UIViewController()
        navigation.pushViewController(unmanaged, animated: false)
        try await until { navigation.topViewController === unmanaged }
        host.retireReturningToRoot()
        XCTAssertTrue(navigation.topViewController === unmanaged)
        XCTAssertEqual(navigation.viewControllers.count, 3)
    }

    func testRejectedSourceAndRetiredHostLeaveTheExactCurrentEntryUntouched() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { outcomes.append($0) }
        )
        let window = show(navigation)
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }
        host.execute(request("list", .push(detail)), animated: false)
        try await until { outcomes.count == 2 }
        let current = navigation.topViewController
        let stale = request("list", .pop(parentID: "list"))
        host.execute(stale, animated: false)
        XCTAssertEqual(outcomes.last, .rejected(stale.identity))
        XCTAssertTrue(navigation.topViewController === current)
        host.retire()
        let retired = request("task-a", .pop(parentID: "list"))
        host.execute(retired, animated: false)
        XCTAssertEqual(outcomes.last, .rejected(retired.identity))
        XCTAssertTrue(navigation.topViewController === current)
    }

    func testRetiringAReplacementCannotReviveTheHostReplacedDuringAdmission() async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        let replacementIdentity = CobraNavigationHostIdentity(context: "workspace", mount: "replacement", tab: "tasks")
        var replacement: CobraNavigationHost?
        var oldOutcomes: [CobraNavigationOutcome] = []
        var currentOutcomes: [CobraNavigationOutcome] = []
        let old = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { outcome in
                oldOutcomes.append(outcome)
                if case .accepted = outcome, replacement == nil {
                    replacement = CobraNavigationHost(
                        identity: replacementIdentity, navigationController: navigation, rootEntry: self.rootEntry,
                        makeController: { _ in UIViewController() }, onOutcome: { currentOutcomes.append($0) }
                    )
                }
            }
        )
        let window = show(navigation)
        defer { old.retire(); replacement?.retire(); window.isHidden = true; window.rootViewController = nil }
        let interrupted = request("list", .push(detail))
        old.execute(interrupted, animated: false)
        XCTAssertEqual(oldOutcomes, [.accepted(interrupted.identity), .cancelled(interrupted.identity)])
        XCTAssertTrue(navigation.topViewController === root)
        let current = try XCTUnwrap(replacement)
        func currentRequest(_ entry: String, _ id: String, _ operation: CobraNavigationOperation) -> CobraNavigationRequest {
            CobraNavigationRequest(identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: replacementIdentity, entryID: entry), operationID: id
            ), operation: operation)
        }
        let push = currentRequest("list", "replacement-push", .push(detail))
        current.execute(push, animated: false)
        try await until { currentOutcomes.count == 2 }
        let pop = currentRequest("task-a", "replacement-pop", .pop(parentID: "list"))
        current.execute(pop, animated: false)
        try await until { currentOutcomes.count == 4 }
        XCTAssertEqual(currentOutcomes.last, .committed(pop.identity, visible: CobraNavigationEntryAddress(host: replacementIdentity, entryID: "list")))
        XCTAssertTrue(navigation.topViewController === root)
        current.retire()

        let stale = request("list", .push(detail))
        old.execute(stale, animated: false)
        try await Task.sleep(nanoseconds: 50_000_000)
        XCTAssertEqual(oldOutcomes.last, .rejected(stale.identity), "restoring a previous delegate must not revive a retired mount")
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(navigation.viewControllers.count, 1)
    }

    func testPushFactoryReentryCannotRebindTheNestedNativeController() async throws {
        try await factoryReentryCannotRebindTheNestedController(replacing: false)
    }

    func testReplaceFactoryReentryCannotRebindTheNestedNativeController() async throws {
        try await factoryReentryCannotRebindTheNestedController(replacing: true)
    }

    private func factoryReentryCannotRebindTheNestedController(replacing: Bool) async throws {
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        let sourceID = replacing ? detail.id : rootEntry.id
        let nestedEntry = CobraNavigationEntry(id: "nested", destination: "detail", parentID: sourceID)
        let nested = request(sourceID, .push(nestedEntry))
        var outcomes: [CobraNavigationOutcome] = []
        var host: CobraNavigationHost!
        host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { entry in
                if entry.id == "outer" {
                    host.execute(nested, animated: false)
                    return navigation.topViewController
                }
                let controller = UIViewController()
                controller.title = entry.id
                return controller
            }, onOutcome: { outcomes.append($0) }
        )
        let window = show(navigation)
        defer { host.retire(); host = nil; window.isHidden = true; window.rootViewController = nil }
        if replacing {
            host.execute(request(rootEntry.id, .push(detail)), animated: false)
            try await until { outcomes.count == 2 }
            outcomes.removeAll()
        }
        let exactSource = try XCTUnwrap(navigation.topViewController)
        let outerEntry = CobraNavigationEntry(id: "outer", destination: "detail", parentID: rootEntry.id)
        let outer = request(sourceID, replacing ? .replace(outerEntry) : .push(outerEntry))
        host.execute(outer, animated: false)
        try await until { outcomes.count >= 3 }
        XCTAssertTrue(outcomes.contains(.rejected(outer.identity)))
        XCTAssertEqual(host.visibleEntry, address(nestedEntry.id))
        XCTAssertEqual(navigation.topViewController?.title, nestedEntry.id)
        XCTAssertTrue(outcomes.contains(.committed(nested.identity, visible: address(nestedEntry.id))))

        let pop = request(nestedEntry.id, .pop(parentID: sourceID))
        host.execute(pop, animated: false)
        try await until {
            outcomes.contains(.rejected(pop.identity)) ||
                outcomes.contains(.committed(pop.identity, visible: self.address(sourceID)))
        }
        XCTAssertEqual(outcomes.last, .committed(pop.identity, visible: address(sourceID)))
        XCTAssertTrue(navigation.topViewController === exactSource)
    }

    private func address(_ entry: String) -> CobraNavigationEntryAddress {
        CobraNavigationEntryAddress(host: identity, entryID: entry)
    }

    private func show(_ navigation: UIViewController) -> UIWindow {
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        return window
    }

    private func until(_ condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(5)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("Native receiving owner did not settle")
        throw NSError(domain: "NavigationHostJourney", code: 1)
    }
}

/// Reports its top page when the test asks for it, or once before `setViewControllers` returns.
private final class ReportingNavigationController: UINavigationController {
    var reportsNewStack = false

    func report() {
        if let top = topViewController { delegate?.navigationController?(self, didShow: top, animated: true) }
    }

    override func setViewControllers(_ viewControllers: [UIViewController], animated: Bool) {
        super.setViewControllers(viewControllers, animated: animated)
        guard reportsNewStack else { return }
        reportsNewStack = false
        report()
    }
}

@MainActor
private final class ExistingStackState: ObservableObject {
    @Published var path = NavigationPath()
    @Published var revision = 0
    @Published var selectedTab = 0
    var renderedRevision = 0
    var renderedTab = 0
    let root = UIViewController()
}

@MainActor
private struct ExistingStackSurface: View {
    @ObservedObject var state: ExistingStackState

    var body: some View {
        TabView(selection: $state.selectedTab) {
            CobraNavigationStack(path: $state.path) {
                VStack {
                    Text("Revision \(state.revision)")
                    CobraControllerHost(factory: { state.root })
                }
                .navigationDestination(for: Int.self) { value in Text("Unmanaged detail \(value)") }
            }
            .tabItem { Text("List") }.tag(0)
            Text("Other root").tabItem { Text("Other") }.tag(1)
        }
        .onChange(of: state.revision) { state.renderedRevision = $0 }
        .onChange(of: state.selectedTab) { state.renderedTab = $0 }
    }
}
