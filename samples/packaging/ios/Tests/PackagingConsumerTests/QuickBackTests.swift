import CobraNavigation
import SwiftUI
import UIKit
import XCTest

/// Pops made while the transition of an earlier pop still runs, in the app's own window scene.
@MainActor
final class QuickBackTests: XCTestCase {
    private var window: UIWindow?
    private var host: CobraNavigationHost?

    override func tearDown() async throws {
        host?.retire()
        window?.isHidden = true
        window?.rootViewController = nil
    }

    func testTwoQuickPopsCommitEachEntryThatLeft() async throws {
        try await popQuickly(2, of: ["list", "detail", "child"])
    }

    func testThreeQuickPopsCommitEachEntryThatLeft() async throws {
        try await popQuickly(3, of: ["list", "one", "two", "three", "four"])
    }

    func testAReplacedRegistryAsksItsOwnGuardOnTheLowerPage() async throws {
        let (state, navigation, lower) = try await showReplacedRegistry()
        navigation.popViewController(animated: true)
        try await until { navigation.transitionCoordinator == nil && lower.view.window != nil }
        try await until { lower.navigationItem.backAction != nil }
        try useBackButton(of: navigation)
        XCTAssertEqual(state.asked, ["lower with registry 2"])
        state.registry.retire()
    }

    /// Without an action of ours, a tap on Back is UIKit's own pop, which asks no guard.
    func testAReplacedRegistryNeverLeavesTheLowerPageWithoutAnAction() async throws {
        try await popToTheLowerPageAfterReplacingTheRegistry()
    }

    /// SwiftUI updates the lower bridge while the push still shows its page, and not again until the page returns.
    func testAReplacedRegistryNeverLeavesAPageBelowOneWithoutABridgeWithoutAnAction() async throws {
        for duringPush in [true, false] {
            try await popToTheLowerPageAfterReplacingTheRegistry(upperHasBridge: false, duringPush: duringPush)
        }
    }

    /// The lower bridge keeps the old registry here for as long as the test wants, so nothing depends on a fast tap.
    func testBackDoesNothingOnALowerPageUntilItsOwnBridgeHasTheNewRegistry() async throws {
        let lowerState = ReplacedRegistryState()
        let upperState = ReplacedRegistryState(registry: lowerState.registry)
        let navigation = makeCobraNavigationController(root: UIViewController())
        try await show(navigation)
        let lower = UIHostingController(rootView: ReplacedRegistryPage(state: lowerState, id: "lower"))
        let upper = UIHostingController(rootView: ReplacedRegistryPage(state: upperState, id: "upper"))
        for page in [lower, upper] {
            navigation.pushViewController(page, animated: false)
            try await until { page.view.window != nil && page.navigationItem.backAction != nil }
        }
        upperState.replaceRegistry()
        try await until { lowerState.registry.gate(for: navigation) == nil && upper.navigationItem.backAction != nil }

        navigation.popViewController(animated: true)
        try await until { navigation.transitionCoordinator == nil && lower.view.window != nil }
        XCTAssertNotNil(lower.navigationItem.backAction)
        try useBackButton(of: navigation)
        XCTAssertTrue(navigation.navigationBar.accessibilityPerformEscape(), "VoiceOver's gesture runs the same action")
        try await Task.sleep(for: .milliseconds(100))
        XCTAssertNil(navigation.transitionCoordinator)
        XCTAssertTrue(navigation.topViewController === lower)
        XCTAssertEqual(lowerState.asked + upperState.asked, [])

        lowerState.adopt(upperState)
        try await until {
            // `until` looks once more at the end, which must not press Back again.
            if lowerState.asked.isEmpty { try? useBackButton(of: navigation) }
            return !lowerState.asked.isEmpty
        }
        try await Task.sleep(for: .milliseconds(100))
        XCTAssertEqual(lowerState.asked, ["lower with registry 2"])
        XCTAssertTrue(navigation.topViewController === lower)
        upperState.registry.retire()
        XCTAssertNil(lower.navigationItem.backAction)
    }

    private func popToTheLowerPageAfterReplacingTheRegistry(
        upperHasBridge: Bool = true, duringPush: Bool = false
    ) async throws {
        let (state, navigation, lower) = try await showReplacedRegistry(upperHasBridge: upperHasBridge, duringPush: duringPush)
        var turns = 0
        var unguarded = 0
        let observer = CFRunLoopObserverCreateWithHandler(nil, CFRunLoopActivity.beforeSources.rawValue, true, 0) { _, _ in
            MainActor.assumeIsolated {
                turns += 1
                if lower.navigationItem.backAction == nil { unguarded += 1 }
            }
        }
        CFRunLoopAddObserver(CFRunLoopGetMain(), observer, .commonModes)
        defer { CFRunLoopRemoveObserver(CFRunLoopGetMain(), observer, .commonModes) }
        navigation.popViewController(animated: true)
        XCTAssertNotNil(lower.navigationItem.backAction, "as soon as the page is on top")
        try await until { navigation.transitionCoordinator == nil && lower.view.window != nil }
        print("Measured: \(unguarded) of \(turns) turns of the run loop without an action, "
            + "bridge on the upper page: \(upperHasBridge), replaced during its push: \(duringPush)")
        XCTAssertGreaterThan(turns, 0)
        XCTAssertEqual(unguarded, 0)
        try useBackButton(of: navigation)
        XCTAssertEqual(state.asked, ["lower with registry 2"])
        state.registry.retire()
        XCTAssertNil(lower.navigationItem.backAction)
    }

    /// Two pages, whose registry was replaced while the upper one was on top or being pushed.
    private func showReplacedRegistry(
        upperHasBridge: Bool = true, duringPush: Bool = false
    ) async throws -> (ReplacedRegistryState, UINavigationController, UIViewController) {
        let state = ReplacedRegistryState()
        let navigation = makeCobraNavigationController(root: UIViewController())
        try await show(navigation)
        let lower = UIHostingController(rootView: ReplacedRegistryPage(state: state, id: "lower"))
        let upper = UIHostingController(rootView: ReplacedRegistryPage(state: state, id: "upper", hasBridge: upperHasBridge))
        navigation.pushViewController(lower, animated: false)
        try await until { lower.view.window != nil && lower.navigationItem.backAction != nil }
        navigation.pushViewController(upper, animated: duringPush)
        if duringPush {
            try await until { navigation.transitionCoordinator != nil }
        } else {
            try await until { lower.view.window == nil && (upper.navigationItem.backAction != nil) == upperHasBridge }
        }
        let former = state.registry
        state.replaceRegistry()
        if upperHasBridge || duringPush { try await until { former.gate(for: navigation) == nil } }
        try await until {
            navigation.transitionCoordinator == nil && upper.view.window != nil
                && (upper.navigationItem.backAction != nil) == upperHasBridge
        }
        return (state, navigation, lower)
    }

    /// No entry that left may be called cancelled, and the last visible entry is the top one.
    private func popQuickly(_ times: Int, of pages: [String]) async throws {
        let stack = try await open(pages)
        for _ in 0..<times {
            stack.log.append("pop, stack \(stack.pages)")
            stack.navigation.popViewController(animated: true)
            try await until { stack.navigation.transitionCoordinator != nil }
        }
        try await until {
            stack.navigation.transitionCoordinator == nil && stack.lastShown === stack.navigation.topViewController
        }
        print("QUICK_BACK \(UIDevice.current.systemVersion) \(pages.joined(separator: " > "))")
        stack.log.forEach { print("QUICK_BACK   \($0)") }

        XCTAssertEqual(stack.pages, Array(pages.dropLast(times)), "Each of the \(times) pops leaves one page")
        let left = pages.suffix(times).reversed()
        let committed = stack.outcomes.filter { $0.hasPrefix("committed") }
        XCTAssertEqual(committed.map { String($0.split(separator: " ")[1]) }, Array(left))
        XCTAssertEqual(stack.outcomes.count, 2 * left.count, "Only accepted and committed: \(stack.outcomes)")
        XCTAssertEqual(stack.host.visibleEntry?.entryID, stack.pages.last)
        XCTAssertEqual(committed.last?.hasSuffix(" at \(try XCTUnwrap(stack.pages.last))"), true)
    }

    private func open(_ pages: [String]) async throws -> QuickBackStack {
        let stack = QuickBackStack(root: pages[0])
        host = stack.host
        try await show(stack.navigation)
        for (parent, page) in zip(pages, pages.dropFirst()) {
            stack.push(page, from: parent)
            try await until { stack.outcomes.last == "committed \(parent) at \(page)" }
        }
        stack.outcomes = []
        stack.log = []
        return stack
    }

    private func show(_ controller: UIViewController) async throws {
        var scene: UIWindowScene?
        try await until {
            scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
                .first { $0.activationState == .foregroundActive }
            return scene != nil
        }
        let window = UIWindow(windowScene: try XCTUnwrap(scene))
        window.rootViewController = controller
        window.makeKeyAndVisible()
        self.window = window
    }

    private func useBackButton(of navigation: UINavigationController) throws {
        navigation.navigationBar.layoutIfNeeded()
        try XCTUnwrap(backButton(in: navigation.navigationBar)).sendActions(for: .touchUpInside)
    }

    private func backButton(in view: UIView) -> UIControl? {
        if let control = view as? UIControl, !control.allTargets.isEmpty { return control }
        return view.subviews.lazy.compactMap { self.backButton(in: $0) }.first
    }

    private func until(line: UInt = #line, _ condition: () -> Bool) async throws {
        let deadline = ContinuousClock.now + .seconds(8)
        while !condition(), ContinuousClock.now < deadline { try await Task.sleep(for: .milliseconds(20)) }
        guard !condition() else { return }
        XCTFail("The stack did not reach the expected state", line: line)
        throw NSError(domain: "QuickBackTests", code: 1)
    }
}

/// A managed stack that writes down its outcomes and UIKit's delegate calls.
@MainActor
private final class QuickBackStack: NSObject, UINavigationControllerDelegate {
    let navigation: UINavigationController
    var outcomes: [String] = []
    var log: [String] = []
    private(set) weak var lastShown: UIViewController?
    private let identity = CobraNavigationHostIdentity(context: "quick-back", mount: UUID().uuidString)
    private(set) var host: CobraNavigationHost!

    init(root: String) {
        navigation = makeCobraNavigationController(root: Self.page(root))
        super.init()
        navigation.delegate = self
        host = CobraNavigationHost(
            identity: identity, navigationController: navigation,
            rootEntry: CobraNavigationEntry(id: root, destination: root, parentID: nil),
            makeController: { Self.page($0.id) }, onOutcome: { [weak self] in self?.record($0) }
        )
    }

    var pages: [String] { navigation.viewControllers.map { $0.title! } }

    func push(_ page: String, from parent: String) {
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: parent), operationID: UUID().uuidString
            ), operation: .push(CobraNavigationEntry(id: page, destination: page, parentID: parent))
        ), animated: false)
    }

    func navigationController(_ navigationController: UINavigationController,
                              willShow viewController: UIViewController, animated: Bool) {
        log.append("willShow \(viewController.title!), stack \(pages)")
    }

    func navigationController(_ navigationController: UINavigationController,
                              didShow viewController: UIViewController, animated: Bool) {
        lastShown = viewController
        log.append("didShow \(viewController.title!), stack \(pages)")
    }

    private func record(_ outcome: CobraNavigationOutcome) {
        let text: String
        switch outcome {
        case .accepted(let request): text = "accepted \(request.source.entryID)"
        case .committed(let request, let visible): text = "committed \(request.source.entryID) at \(visible.entryID)"
        case .cancelled(let request): text = "cancelled \(request.source.entryID)"
        case .rejected(let request): text = "rejected \(request.source.entryID)"
        }
        outcomes.append(text)
        log.append(text)
    }

    private static func page(_ id: String) -> UIViewController {
        let page = UIViewController()
        page.title = id
        page.view.backgroundColor = .systemBackground
        return page
    }
}

@MainActor
private final class ReplacedRegistryState: ObservableObject {
    @Published private(set) var registry: CobraSystemBackGateRegistry
    private(set) var generation = 1
    let permit = CobraSystemPopPermit()
    var asked: [String] = []

    init(registry: CobraSystemBackGateRegistry? = nil) { self.registry = registry ?? Self.makeRegistry() }

    func replaceRegistry() {
        generation += 1
        registry = Self.makeRegistry()
    }

    func adopt(_ other: ReplacedRegistryState) {
        generation = other.generation
        registry = other.registry
    }

    private static func makeRegistry() -> CobraSystemBackGateRegistry {
        CobraSystemBackGateRegistry(onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in })
    }
}

private struct ReplacedRegistryPage: View {
    @ObservedObject var state: ReplacedRegistryState
    let id: String
    var hasBridge = true

    var body: some View {
        let generation = state.generation
        Text(id).background {
            if hasBridge {
                CobraSystemBackBridge(
                    route: AnyHashable(id), registry: state.registry,
                    requestOuterPop: { _ in state.asked.append("\(id) with registry \(generation)"); return false },
                    systemPopPermit: state.permit, onAuthorisedBackButtonPop: {}
                )
            }
        }
    }
}
