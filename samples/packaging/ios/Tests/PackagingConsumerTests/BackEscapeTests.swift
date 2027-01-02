import PackagingSample
import UIKit
import XCTest
@testable import PackagingApp

/// Performs VoiceOver's escape gesture on the real navigation bar, and as VoiceOver does from the element it is on.
/// UIKit answers it by going back only while an assistive technology is on, so what depends on UIKit's own answer
/// is checked only with VoiceOver on.
@MainActor
final class BackEscapeTests: XCTestCase {
    override func setUp() async throws {
        print("VoiceOver is \(UIAccessibility.isVoiceOverRunning ? "on" : "off")")
    }

    func testEscapeAsksOnceAndKeepsARefusedForm() async throws {
        try await eachBridge { form in
            form.state.note = "Half-finished"
            XCTAssertTrue(form.escape(), "Answered, so it goes no further")
            try await form.settle()
            XCTAssertEqual(form.state.asked, 1)
            XCTAssertTrue(form.state.isAsking)
            XCTAssertEqual(form.pages, ["Lists", "Tasks", "Form"])
            XCTAssertEqual(form.state.note, "Half-finished")
            XCTAssertEqual(form.state.outcomes, [])
        }
    }

    func testVoiceOversActionOnBackOrInTheFormAsksOnce() async throws {
        try skipWithoutVoiceOver()
        try await eachBridge { form in
            let note = try XCTUnwrap(form.top?.view.all.first { $0 is UITextField })
            for (asked, element) in try [form.backButton(), note, form.navigation.navigationBar].enumerated() {
                XCTAssertTrue(try element.performVoiceOversEscape())
                try await form.settle()
                XCTAssertEqual(form.state.asked, asked + 1, "\(type(of: element))")
                XCTAssertEqual(form.pages, ["Lists", "Tasks", "Form"], "\(type(of: element))")
            }
        }
    }

    func testEscapeDuringASaveKeepsTheFormWithoutAQuestion() async throws {
        try await eachBridge { form in
            form.state.note = "Half-finished"
            form.state.isSaving = true
            XCTAssertTrue(form.escape())
            try await form.settle()
            XCTAssertEqual(form.state.asked, 1)
            XCTAssertFalse(form.state.isAsking)
            XCTAssertEqual(form.pages, ["Lists", "Tasks", "Form"])
            XCTAssertEqual(form.state.outcomes, [])
        }
    }

    func testEscapeGoesBackOneScreenWhenLeavingIsAllowed() async throws {
        try await eachBridge { form in
            form.state.mayLeave = true
            XCTAssertTrue(form.escape())
            try await form.settle()
            XCTAssertEqual(form.state.asked, 1)
            XCTAssertEqual(form.pages, ["Lists", "Tasks"])
            XCTAssertEqual(form.state.outcomes, ["accepted", "committed Tasks"])
        }
    }

    func testUIKitAnswersOnTheScreenBelowAGuardedOne() async throws {
        try await eachBridge { form in
            form.state.mayLeave = true
            form.escape()
            try await form.settle()
            try await assertUIKitAnswers(form, asked: 1, leaves: ["Lists"])
        }
    }

    func testRemovingTheBridgeReturnsUIKitsAnswer() async throws {
        try await eachBridge { form in
            let own = UIBarButtonItem(title: "Own", style: .plain, target: nil, action: nil)
            try form.below.navigationItem.backBarButtonItem = own
            form.escape()
            XCTAssertEqual(form.state.asked, 1)
            form.state.hasBridge = false
            try await eventually(context: "visible pages: \(form.pages)") { form.top?.navigationItem.backAction == nil }
            XCTAssertTrue(try form.below.navigationItem.backBarButtonItem === own)
            try await assertUIKitAnswers(form, asked: 1, leaves: ["Lists", "Tasks"])
        }
    }

    func testRetiringTheBridgeReturnsUIKitsAnswer() async throws {
        let form = try await open(childBridge: false)
        let own = UIBarButtonItem(title: "Own", style: .plain, target: nil, action: nil)
        try form.below.navigationItem.backBarButtonItem = own
        form.escape()
        XCTAssertEqual(form.state.asked, 1)
        form.scene.registry.retire()
        XCTAssertTrue(try form.below.navigationItem.backBarButtonItem === own)
        try await assertUIKitAnswers(form, asked: 1, leaves: ["Lists", "Tasks"])
    }

    func testABridgeKeepsTheBackItemThatTheAppSetBeforeIt() async throws {
        try await eachBridge { form in
            form.state.hasBridge = false
            try await eventually(context: "visible pages: \(form.pages)") { form.top?.navigationItem.backAction == nil }
            let own = UIBarButtonItem(title: "Own", style: .plain, target: nil, action: nil)
            try form.below.navigationItem.backBarButtonItem = own
            form.state.hasBridge = true
            try await eventually(context: "visible pages: \(form.pages)") { form.top?.navigationItem.backAction != nil }
            try await form.settle()
            XCTAssertTrue(try form.below.navigationItem.backBarButtonItem === own, "after the bridge was added")
            form.escape()
            XCTAssertEqual(form.state.asked, 1)
            if form.state.usesChildBridge { form.state.hasBridge = false } else { form.scene.registry.retire() }
            try await eventually(context: "visible pages: \(form.pages)") { form.top?.navigationItem.backAction == nil }
            XCTAssertTrue(try form.below.navigationItem.backBarButtonItem === own, "after it was removed or retired")
            try await assertUIKitAnswers(form, asked: 1, leaves: ["Lists", "Tasks"])
        }
    }

    func testEscapeFirstEndsASearch() async throws {
        try await eachBridge { form in
            let search = UISearchController()
            form.top?.navigationItem.searchController = search
            form.navigation.navigationBar.layoutIfNeeded()
            search.isActive = true
            try await eventually(context: "visible pages: \(form.pages)") {
                search.presentingViewController != nil && !search.isBeingPresented
            }
            let isAnswered = form.escape()
            try await form.settle()
            if UIAccessibility.isVoiceOverRunning { XCTAssertTrue(isAnswered) }
            XCTAssertEqual(search.isActive, !isAnswered)
            XCTAssertEqual(form.state.asked, 0)
            XCTAssertEqual(form.pages, ["Lists", "Tasks", "Form"])
        }
    }

    /// UIKit goes back even while its Back button is hidden.
    func testEscapeAsksWhileBackIsHidden() async throws {
        try await eachBridge { form in
            form.top?.navigationItem.hidesBackButton = true
            try await form.settle()
            XCTAssertTrue(form.escape())
            try await form.settle()
            XCTAssertEqual(form.state.asked, 1)
            XCTAssertEqual(form.pages, ["Lists", "Tasks", "Form"])
        }
    }

    func testEscapeDoesNotMoveAGuardedStep() async throws {
        try await eachStepSheet { steps in
            try await steps.guardBack(true)
            XCTAssertTrue(steps.escape(), "Answered, so it goes no further")
            try await steps.staysOnDate()
            XCTAssertEqual(steps.probe.received, [])
        }
    }

    func testVoiceOversActionOnBackOrInAGuardedStepDoesNotMoveIt() async throws {
        try skipWithoutVoiceOver()
        try await eachStepSheet { steps in
            try await steps.guardBack(true)
            for element in try [steps.backButton(), XCTUnwrap(steps.top?.view)] {
                XCTAssertTrue(try element.performVoiceOversEscape())
                try await steps.staysOnDate()
            }
            XCTAssertEqual(steps.probe.received, [])
        }
    }

    /// The gesture was refused, so it must not come back as a second step once the guard ends.
    func testAGuardThatEndsRightAfterEscapeLosesOnlyTheStepOfTheNextTap() async throws {
        try await eachStepSheet { steps in
            steps.probe.removesSteps = true
            try await steps.guardBack(true)
            steps.escape()
            try await steps.guardBack(false)
            UIControl().sendAction(try XCTUnwrap(steps.date.navigationItem.backAction))
            try await steps.settle()
            XCTAssertEqual(steps.probe.received, ["back"])
            XCTAssertEqual(steps.pages, ["Lists", "Items"])
        }
    }

    func testEscapeAsksForOneStepBack() async throws {
        try await eachStepSheet { steps in
            XCTAssertTrue(steps.escape())
            try await steps.staysOnDate()
            XCTAssertEqual(steps.probe.received, ["back"], "The caller kept the step")

            steps.probe.removesSteps = true
            XCTAssertTrue(steps.escape())
            try await steps.settle()
            XCTAssertEqual(steps.probe.received, ["back", "back"])
            XCTAssertEqual(steps.pages, ["Lists", "Items"])

            steps.escape()
            try await steps.settle()
            XCTAssertEqual(steps.pages, ["Lists"])
            XCTAssertFalse(steps.escape(), "The first step has no Back")
            try await steps.settle()
            XCTAssertEqual(steps.probe.received, ["back", "back", "back"])
        }
    }

    func testEscapeFirstEndsASearchInAStep() async throws {
        try await eachStepSheet { steps in
            let search = UISearchController()
            steps.top?.navigationItem.searchController = search
            steps.navigation.navigationBar.layoutIfNeeded()
            search.isActive = true
            try await eventually(context: "visible pages: \(steps.pages)") {
                search.presentingViewController != nil && !search.isBeingPresented
            }
            let isAnswered = steps.escape()
            try await steps.settle()
            if UIAccessibility.isVoiceOverRunning { XCTAssertTrue(isAnswered) }
            XCTAssertEqual(search.isActive, !isAnswered)
            XCTAssertEqual(steps.probe.received, [])
            XCTAssertEqual(steps.pages, ["Lists", "Items", "Date"])

            search.isActive = false
            try await eventually(context: "visible pages: \(steps.pages)") { search.presentingViewController == nil }
            XCTAssertTrue(steps.escape())
            try await steps.settle()
            XCTAssertEqual(steps.probe.received, ["back"], "Without an open search it asks again")
        }
    }

    func testEventuallyThrowsWithVisiblePagesOnTimeout() async {
        let navigation = UINavigationController(rootViewController: UIViewController())
        navigation.topViewController?.title = "Lists"
        let pages = navigation.viewControllers.map { $0.navigationItem.title ?? $0.title ?? "" }
        let start = ContinuousClock.now
        var reachedAfter = false
        var caughtError: Error?
        do {
            try await eventually(timeout: .milliseconds(80), context: "visible pages: \(pages)") { false }
            reachedAfter = true
        } catch {
            caughtError = error
        }
        let elapsed = ContinuousClock.now - start
        XCTAssertFalse(reachedAfter)
        XCTAssertGreaterThanOrEqual(elapsed, .milliseconds(80))
        guard let error = caughtError else {
            XCTFail("Expected eventually to throw when the predicate stays false")
            return
        }
        XCTAssertTrue(error is TimedOutWaitingForState)
        XCTAssertTrue(String(describing: error).contains("Lists"), String(describing: error))
    }

    func testEventuallyThrowsWhenReadyOnlyAfterDeadline() async {
        let navigation = UINavigationController(rootViewController: UIViewController())
        navigation.topViewController?.title = "Lists"
        let pages = navigation.viewControllers.map { $0.navigationItem.title ?? $0.title ?? "" }

        // Case 1: sleep wakes up past the deadline when the UI is finally ready, and sleep is capped at remaining time.
        var sleptDurations: [Duration] = []
        var ready = false
        var reachedAfterSleep = false
        var sleepError: Error?
        do {
            try await eventually(
                timeout: .milliseconds(10),
                context: "visible pages: \(pages)",
                sleep: { duration in
                    sleptDurations.append(duration)
                    try await Task.sleep(for: .milliseconds(40))
                    ready = true
                }
            ) { ready }
            reachedAfterSleep = true
        } catch {
            sleepError = error
        }
        XCTAssertFalse(reachedAfterSleep)
        XCTAssertFalse(sleptDurations.isEmpty)
        XCTAssertTrue(sleptDurations.allSatisfy { $0 <= .milliseconds(10) }, "\(sleptDurations)")
        guard let firstError = sleepError else {
            XCTFail("Expected eventually to throw when readiness is first observed after expiry")
            return
        }
        XCTAssertTrue(firstError is TimedOutWaitingForState)
        XCTAssertTrue(String(describing: firstError).contains("Lists"), String(describing: firstError))

        // Case 2: predicate itself finishes after the deadline and returns true.
        let start = ContinuousClock.now
        var reachedAfterPredicate = false
        var predicateError: Error?
        do {
            try await eventually(timeout: .milliseconds(20), context: "visible pages: \(pages)") {
                while ContinuousClock.now < start + .milliseconds(35) {}
                return true
            }
            reachedAfterPredicate = true
        } catch {
            predicateError = error
        }
        XCTAssertFalse(reachedAfterPredicate)
        guard let secondError = predicateError else {
            XCTFail("Expected eventually to throw when predicate returns true after the deadline")
            return
        }
        XCTAssertTrue(secondError is TimedOutWaitingForState)
        XCTAssertTrue(String(describing: secondError).contains("Lists"), String(describing: secondError))
    }

    func testBelowThrowsWithVisiblePagesWhenStackHasOneController() {
        let scene = GuardedBackScene(usesChildBridge: false)
        scene.retire()
        addTeardownBlock { @MainActor in scene.retire() }
        let only = UIViewController()
        only.title = "OnlyPage"
        scene.controller.viewControllers = [only]
        let form = OpenForm(scene: scene)
        var caughtError: Error?
        do {
            _ = try form.below
        } catch {
            caughtError = error
        }
        guard let error = caughtError else {
            XCTFail("Expected below to throw when stack has one controller")
            return
        }
        XCTAssertTrue(error is MissingPageBelow)
        XCTAssertTrue(String(describing: error).contains("OnlyPage"), String(describing: error))
    }

    private func assertUIKitAnswers(_ form: OpenForm, asked: Int, leaves pages: [String]) async throws {
        let before = form.pages
        let isAnswered = form.escape()
        try await form.settle()
        XCTAssertEqual(form.state.asked, asked)
        if UIAccessibility.isVoiceOverRunning { XCTAssertTrue(isAnswered) }
        XCTAssertEqual(form.pages, isAnswered ? pages : before)
    }

    private func eachBridge(_ check: (OpenForm) async throws -> Void) async throws {
        for childBridge in [false, true] { try await check(open(childBridge: childBridge)) }
    }

    private func open(childBridge: Bool) async throws -> OpenForm {
        let form = OpenForm(scene: GuardedBackScene(usesChildBridge: childBridge))
        try show(form.scene.controller)
        addTeardownBlock { @MainActor in form.scene.retire() }
        try await eventually(context: "visible pages: \(form.pages)") {
            form.scene.isReady && form.top?.navigationItem.backAction != nil
        }
        return form
    }

    private func eachStepSheet(_ check: (OpenSteps) async throws -> Void) async throws {
        for fullScreen in [false, true] {
            let probe = StepBackProbe(fullScreen: fullScreen)
            let screen = probe.createScreen()
            try show(screen)
            addTeardownBlock { @MainActor in screen.dismiss(animated: false) }
            func sheet() -> UINavigationController? { screen.presentedViewController as? UINavigationController }
            try await eventually(
                context: "visible pages: \(sheet().map { $0.viewControllers.map { $0.navigationItem.title ?? $0.title ?? "" } } ?? [])"
            ) { sheet().map { $0.view.window != nil && !$0.isBeingPresented } == true }
            let navigation = try XCTUnwrap(sheet())
            try await check(OpenSteps(probe: probe, navigation: navigation, date: XCTUnwrap(navigation.topViewController)))
        }
    }

    private func skipWithoutVoiceOver() throws {
        try XCTSkipUnless(UIAccessibility.isVoiceOverRunning, "Only VoiceOver performs this action")
    }

    private func show(_ controller: UIViewController) throws {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        window.rootViewController = controller
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor in
            window.isHidden = true
            window.rootViewController = nil
        }
    }
}

private struct TimedOutWaitingForState: Error, CustomStringConvertible, LocalizedError {
    let context: String
    var description: String { "The screen did not reach the expected state (\(context))" }
    var errorDescription: String? { description }
}

private struct MissingPageBelow: Error, CustomStringConvertible, LocalizedError {
    let pages: [String]
    var description: String { "Expected a page below the top screen, visible pages: \(pages)" }
    var errorDescription: String? { description }
}

@MainActor
private func eventually(
    timeout: Duration = .seconds(8),
    context: @autoclosure () -> String,
    sleep: (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
    _ predicate: () -> Bool
) async throws {
    let deadline = ContinuousClock.now + timeout
    while true {
        guard ContinuousClock.now < deadline else { throw TimedOutWaitingForState(context: context()) }
        if predicate() {
            guard ContinuousClock.now < deadline else { throw TimedOutWaitingForState(context: context()) }
            return
        }
        let remaining = deadline - ContinuousClock.now
        guard remaining > .zero else { throw TimedOutWaitingForState(context: context()) }
        try await sleep(min(remaining, .milliseconds(20)))
    }
}

private struct UnfinishedTransition: Error {
    let pages: [String]
}

@MainActor
private protocol OpenStack {
    var navigation: UINavigationController { get }
}

@MainActor
private extension OpenStack {
    var top: UIViewController? { navigation.topViewController }
    var pages: [String] { navigation.viewControllers.map { $0.navigationItem.title ?? $0.title ?? "" } }

    @discardableResult
    func escape() -> Bool { navigation.navigationBar.accessibilityPerformEscape() }

    /// A Back button with a `backAction` reports to a view directly inside the bar. Other bar items do not.
    func backButton() throws -> UIView {
        let bar = navigation.navigationBar
        return try XCTUnwrap(bar.all.first { view in
            (view as? UIControl)?.allTargets.contains { ($0 as? UIView)?.superview === bar } == true
        })
    }

    /// A late question or a second move would arrive within these frames.
    func settle() async throws {
        try await Task.sleep(for: .milliseconds(500))
        let deadline = ContinuousClock.now + .seconds(8)
        while navigation.transitionCoordinator != nil {
            guard ContinuousClock.now < deadline else { throw UnfinishedTransition(pages: pages) }
            try await Task.sleep(for: .milliseconds(20))
        }
        try await Task.sleep(for: .milliseconds(100))
    }
}

@MainActor
private struct OpenForm: OpenStack {
    let scene: GuardedBackScene
    var state: GuardedBackState { scene.state }
    var navigation: UINavigationController { scene.controller }
    var below: UIViewController {
        get throws {
            guard navigation.viewControllers.indices.contains(1) else {
                throw MissingPageBelow(pages: pages)
            }
            return navigation.viewControllers[1]
        }
    }
}

@MainActor
private struct OpenSteps: OpenStack {
    let probe: StepBackProbe
    let navigation: UINavigationController
    /// The step that is on top at first.
    let date: UIViewController

    func guardBack(_ guarded: Bool) async throws {
        probe.guarded = guarded
        try await eventually(context: "visible pages: \(pages)") {
            navigation.interactivePopGestureRecognizer?.isEnabled == !guarded
        }
    }

    /// UIKit's own answer takes the step away at once, and the sheet can put it back about half a second later.
    func staysOnDate() async throws {
        let end = ContinuousClock.now + .seconds(1)
        repeat {
            XCTAssertEqual(pages, ["Lists", "Items", "Date"])
            XCTAssertTrue(top === date, "The same screen")
            guard top === date else { break }
            try await Task.sleep(for: .milliseconds(10))
        } while ContinuousClock.now < end
        try await settle()
        XCTAssertEqual(pages, ["Lists", "Items", "Date"])
    }
}

@MainActor
private extension UIView {
    var all: [UIView] { [self] + subviews.flatMap(\.all) }

    /// The call by which VoiceOver delivers the gesture to the element it is on. UIKit then looks for who answers.
    func performVoiceOversEscape() throws -> Bool {
        let selector = NSSelectorFromString("_iosAccessibilityPerformAction:withValue:fencePort:")
        try XCTSkipUnless(responds(to: selector), "This iOS version has no such call")
        typealias Perform = @convention(c) (UIView, Selector, Int32, AnyObject?, UInt32) -> Bool
        return unsafeBitCast(method(for: selector), to: Perform.self)(self, selector, 2013, nil, 0)
    }
}
