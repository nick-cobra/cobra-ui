import ReferenceShared
import UIKit
import XCTest
@testable import ReferenceApp

/// Hosted in the app: a rebuilt root view shows a running operation, and its result is applied once.
/// The history it is rebuilt from must also survive a tap that lands while a step is still opening.
@MainActor
final class RemountTests: XCTestCase {
    private let service = HeldService()
    private lazy var state = ReferenceObservationKt.createReferenceState(service: service)
    private var window: UIWindow!

    override func setUp() async throws {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        window.makeKeyAndVisible()
        mount()
    }

    override func tearDown() async throws {
        window.isHidden = true
        window.rootViewController = nil
    }

    func testRemountingDuringSignInKeepsTheFormAndCompletesItOnce() async throws {
        try await waitFor("Email")
        state.signInForm.email = "alex@example.com"
        let passwordField = try await waitFor("Password")
        XCTAssertTrue(passwordField.accessibilityActivate())
        try await eventually("the password to be focused") { self.firstResponder(in: self.window) is any UIKeyInput }
        (firstResponder(in: window) as? any UIKeyInput)?.insertText("garden-42")
        try await eventually("the typed password") { self.element("Password")?.accessibilityValue == "•••••••••" }
        try await activate("Sign in")
        try await waitFor("Signing in")

        try await remount()
        let button = try await waitFor("Signing in")
        XCTAssertTrue(button.accessibilityTraits.contains(.notEnabled))
        let email = try await waitFor("Email")
        XCTAssertEqual(email.accessibilityValue, "alex@example.com")
        let password = try await waitFor("Password")
        XCTAssertEqual(password.accessibilityValue, "•••••••••")
        XCTAssertEqual(service.signIns.count, 1, "A rebuilt root must not start the sign-in again")

        service.signIns[0](heldAccount, nil)
        try await waitFor("Water the garden")
        XCTAssertNil(element("Signing in"))
        XCTAssertEqual(service.signIns.count, 1)
    }

    func testRemountingDuringASaveKeepsTheFormAndCompletesItOnce() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        try await activate("Edit")
        try await waitFor("Notes")
        try await eventually("the form to settle") { self.state.currentSession?.routes().count == 3 }
        let form = try XCTUnwrap(state.currentSession?.routes().last?.form)
        form.title = "Water the balcony"
        form.notes = "Kept notes"
        try await activate("Save")
        try await waitFor("Saving")

        try await remount()
        let button = try await waitFor("Saving")
        XCTAssertTrue(button.accessibilityTraits.contains(.notEnabled))
        let title = try await waitFor("Title")
        XCTAssertEqual(title.accessibilityValue, "Water the balcony")
        let notes = try await waitFor("Notes")
        XCTAssertEqual(notes.accessibilityValue, "Kept notes")
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail", "Edit task"])

        service.saves[0](KotlinBoolean(bool: true), nil)
        try await eventually("the detail to return") {
            self.navigationController?.viewControllers.map(\.title) == ["Tasks", "Task detail"]
        }
        try await waitFor("Water the balcony")
        try await eventually("the form to be dropped") { self.state.currentSession?.routes().count == 2 }
        // A result applied twice would go on to leave the detail too.
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail"])
        XCTAssertEqual(state.currentSession?.routes().count, 2)
        XCTAssertNotNil(element("Edit"))
        XCTAssertEqual(service.saves.count, 1)
    }

    func testASecondRowTappedWhileATaskOpensDoesNotLoseThatTask() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        let first = try await waitFor("Water the garden")
        let second = try await waitFor("Book the hall")
        XCTAssertTrue(first.accessibilityActivate())
        XCTAssertEqual(state.currentSession?.routes().count, 1, "The second tap must land before the task has settled")
        _ = second.accessibilityActivate()
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }

        try await activate("Edit")
        try await eventually("the task and its form in the history") {
            self.state.currentSession?.routes().map(\.taskId) == [nil, "one", "one"]
        }
        let form = try XCTUnwrap(state.currentSession?.routes().last?.form)
        form.title = "Water the balcony"
        try await activate("Save")
        try await waitFor("Saving")
        try await remount()
        try await waitFor("Saving")
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail", "Edit task"])
        service.saves[0](KotlinBoolean(bool: true), nil)
        try await eventually("the detail to return") { self.state.currentSession?.routes().count == 2 }
        try await eventually("the tabs to come back") { self.tabBar?.isHidden == false }
    }

    func testBackPressedWhileTheFormOpensDoesNotLoseTheForm() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        try await activate("Edit")
        try await eventually("the form's Back button") {
            self.navigationController?.topViewController?.title == "Edit task"
                && self.navigationController?.topViewController?.navigationItem.backAction != nil
        }
        let back = try XCTUnwrap(navigationController?.topViewController?.navigationItem.backAction)
        XCTAssertEqual(state.currentSession?.routes().count, 2, "Back must be pressed before the form has settled")
        UIButton(type: .system, primaryAction: back).sendActions(for: .primaryActionTriggered)

        try await eventually("the native push to finish") { self.navigationController?.transitionCoordinator == nil }
        try await waitFor("Notes")
        try await eventually("the form in the history") { self.state.currentSession?.routes().last?.form != nil }
        XCTAssertEqual(tabBar?.isHidden, true)
    }

    func testSavePressedWhileTheFormOpensWaitsUntilTheFormIsInTheHistory() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        try await activate("Edit")
        try await activate("Save")
        XCTAssertEqual(state.currentSession?.routes().count, 2, "Save must be pressed before the form has settled")
        XCTAssertEqual(service.saves.count, 0, "A root rebuilt now would lose the form of a running save")

        try await remount()
        try await waitFor("Edit")
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail"])
        try await activate("Edit")
        try await eventually("the form to settle") { self.state.currentSession?.routes().count == 3 }
        try await activate("Save")
        try await waitFor("Saving")
        XCTAssertEqual(service.saves.count, 1)
    }

    func testSavePressedWhileTheFormLeavesStartsNothing() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        try await activate("Edit")
        try await eventually("the form to settle") { self.state.currentSession?.routes().count == 3 }
        try await eventually("the form's Back button") {
            self.navigationController?.topViewController?.navigationItem.backAction != nil
        }
        let form = try XCTUnwrap(state.currentSession?.routes().last?.form)
        let back = try XCTUnwrap(navigationController?.topViewController?.navigationItem.backAction)
        let save = try await waitFor("Save")
        UIButton(type: .system, primaryAction: back).sendActions(for: .primaryActionTriggered)
        XCTAssertNotNil(navigationController?.transitionCoordinator, "The form must be on its way out")
        XCTAssertEqual(state.currentSession?.routes().count, 3, "Save must be pressed before the form has left")
        _ = save.accessibilityActivate()
        XCTAssertEqual(service.saves.count, 0, "The form of this save is about to be dropped")
        XCTAssertFalse(form.isSaving)

        try await eventually("the detail to return") { self.state.currentSession?.routes().count == 2 }
        try await remount()
        try await waitFor("Edit")
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail"])
    }

    func testDueDatePressedWhileTheFormLeavesOpensNothing() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        try await activate("Edit")
        try await eventually("the form to settle") { self.state.currentSession?.routes().count == 3 }
        try await eventually("the form's Back button") {
            self.navigationController?.topViewController?.navigationItem.backAction != nil
        }
        let form = try XCTUnwrap(state.currentSession?.routes().last?.form)
        let back = try XCTUnwrap(navigationController?.topViewController?.navigationItem.backAction)
        let dueDate = try await waitFor("Due date")
        UIButton(type: .system, primaryAction: back).sendActions(for: .primaryActionTriggered)
        XCTAssertNotNil(navigationController?.transitionCoordinator, "The form must be on its way out")
        _ = dueDate.accessibilityActivate()
        XCTAssertFalse(form.isChoosingDate, "The date picker of this form would open over the detail")

        try await eventually("the detail to return") { self.state.currentSession?.routes().count == 2 }
        try await waitFor("Edit")
        XCTAssertNil(navigationController?.presentedViewController)
    }

    func testVoiceOversEscapeGestureOnTheBarAsksLikeATap() async throws {
        let form = try await openChangedForm()
        XCTAssertTrue(try escape(from: XCTUnwrap(navigationController?.navigationBar)))
        try await eventually("the question") { form.isAskingToDiscard }
        try await eventually("the question on screen") { self.navigationController?.transitionCoordinator == nil }
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail", "Edit task"])
        XCTAssertEqual(form.title, "Water the balcony")
    }

    func testVoiceOversEscapeGestureInsideTheFormNeverLosesIt() async throws {
        let form = try await openChangedForm()
        var deepest = try XCTUnwrap(navigationController?.topViewController?.view)
        while let child = deepest.subviews.last { deepest = child }
        print("Escape from the content was answered: \(try escape(from: deepest))")
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail", "Edit task"])
        XCTAssertEqual(form.title, "Water the balcony")
    }

    func testVoiceOversEscapeGestureDuringASaveDoesNothing() async throws {
        let form = try await openChangedForm()
        try await activate("Save")
        try await waitFor("Saving")
        XCTAssertTrue(try escape(from: XCTUnwrap(navigationController?.navigationBar)))
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail", "Edit task"])
        XCTAssertFalse(form.isAskingToDiscard)
        service.saves[0](KotlinBoolean(bool: true), nil)
        try await eventually("the detail to return") { self.state.currentSession?.routes().count == 2 }
        XCTAssertTrue(try escape(from: XCTUnwrap(navigationController?.navigationBar)))
        try await eventually("the list to return") { self.state.currentSession?.routes().count == 1 }
        XCTAssertFalse(try escape(from: XCTUnwrap(navigationController?.navigationBar)))
    }

    private func openChangedForm() async throws -> TaskForm {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        try await activate("Edit")
        try await eventually("the form to settle") { self.state.currentSession?.routes().count == 3 }
        let form = try XCTUnwrap(state.currentSession?.routes().last?.form)
        form.title = "Water the balcony"
        return form
    }

    /// The gesture goes to the focused element and then up its responders until one answers.
    private func escape(from view: UIView) throws -> Bool {
        var responder: UIResponder? = view
        while let current = responder {
            if current.accessibilityPerformEscape() { return true }
            responder = current.next
        }
        return false
    }

    func testEditArrivingAfterItsFormHasOpenedOpensNoSecondForm() async throws {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        let edit = try await waitFor("Edit")
        XCTAssertTrue(edit.accessibilityActivate())
        try await eventually("the form to settle") { self.state.currentSession?.routes().count == 3 }
        let form = state.currentSession?.routes().last?.form

        XCTAssertTrue(edit.accessibilityActivate(), "The late tap must reach the detail screen")
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(navigationController?.viewControllers.map(\.title), ["Tasks", "Task detail", "Edit task"])
        XCTAssertTrue(state.currentSession?.routes().last?.form === form)
    }

    func testATabTappedRightAfterEditDoesNotHideTheForm() async throws { try await tapEditAndATab(editFirst: true) }

    func testATabTappedRightBeforeEditDoesNotHideTheForm() async throws { try await tapEditAndATab(editFirst: false) }

    func testEditArrivingAfterTheAccountTabIsShownOpensNoForm() async throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("Selecting a tab from a test needs UITab") }
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        let edit = try await waitFor("Edit")
        let tabs = try XCTUnwrap(tabBarController)
        select(tabs.tabs[1], in: tabs)
        try await waitFor("Sign out")
        try await eventually("the Account tab") { self.state.currentSession?.selectedTab == ReferenceTab.account }

        XCTAssertTrue(edit.accessibilityActivate(), "The late tap must reach the detail screen")
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(state.currentSession?.routes().count, 2, "A form behind the Account tab cannot be reached")
        XCTAssertEqual(tabBar?.isHidden, false)
        XCTAssertNotNil(element("Sign out"))

        select(tabs.tabs[0], in: tabs)
        try await eventually("the Tasks tab") { self.state.currentSession?.selectedTab == ReferenceTab.tasks }
        try await activate("Edit")
        try await eventually("the form to settle") { self.state.currentSession?.routes().last?.form != nil }
    }

    private func tapEditAndATab(editFirst: Bool) async throws {
        guard #available(iOS 18.0, *) else { throw XCTSkip("Selecting a tab from a test needs UITab") }
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await waitFor("Water the garden")
        let tabs = try XCTUnwrap(tabBarController)
        select(tabs.tabs[1], in: tabs)
        try await waitFor("Sign out")
        XCTAssertEqual(state.currentSession?.selectedTab, ReferenceTab.account)
        select(tabs.tabs[0], in: tabs)
        try await eventually("the Tasks tab") { self.state.currentSession?.selectedTab == ReferenceTab.tasks }
        try await activate("Water the garden")
        try await eventually("the detail to settle") { self.state.currentSession?.routes().count == 2 }
        let edit = try await waitFor("Edit")
        if !editFirst { select(tabs.tabs[1], in: tabs) }
        XCTAssertTrue(edit.accessibilityActivate())
        XCTAssertEqual(state.currentSession?.routes().count, 2, "The tab must be tapped before the form has settled")
        if editFirst { select(tabs.tabs[1], in: tabs) }
        try await eventually("the form to settle") { self.state.currentSession?.routes().last?.form != nil }
        try await waitFor("Notes")
        try await eventually("no way to sign out") { self.element("Sign out") == nil }
        XCTAssertEqual(state.currentSession?.selectedTab, ReferenceTab.tasks)
    }

    private let heldAccount = Account(email: "alex@example.com", tasks: [
        TaskItem(id: "one", title: "Water the garden", notes: "Start with the tomatoes.",
                 dueDate: Kotlinx_datetimeLocalDate(year: 2027, month: 3, day: 12)),
        TaskItem(id: "two", title: "Book the hall", notes: "",
                 dueDate: Kotlinx_datetimeLocalDate(year: 2027, month: 3, day: 18))
    ])

    private func mount() { window.rootViewController = makeReferenceRootController(state: state) }

    private func remount() async throws {
        let before = Weak(window.rootViewController)
        let stack = Weak(navigationController)
        mount()
        XCTAssertFalse(window.rootViewController === before.value)
        try await eventually("a new navigation stack") {
            self.state.currentSession == nil || (self.navigationController != nil && self.navigationController !== stack.value)
        }
    }

    private var navigationController: UINavigationController? {
        func find(_ controller: UIViewController?) -> UINavigationController? {
            guard let controller else { return nil }
            if let found = controller as? UINavigationController, found.viewControllers.first?.title == "Tasks" { return found }
            return controller.children.lazy.compactMap(find).first
        }
        return find(window.rootViewController)
    }

    private var tabBarController: UITabBarController? {
        func find(_ controller: UIViewController?) -> UITabBarController? {
            controller as? UITabBarController ?? controller?.children.lazy.compactMap(find).first
        }
        return find(window.rootViewController)
    }

    /// Selects a tab and tells its owner, as UIKit does for a tap.
    @available(iOS 18.0, *)
    private func select(_ tab: UITab, in tabs: UITabBarController) {
        guard tabs.delegate?.tabBarController?(tabs, shouldSelectTab: tab) ?? true else { return }
        let previous = tabs.selectedTab
        tabs.selectedTab = tab
        tabs.delegate?.tabBarController?(tabs, didSelectTab: tab, previousTab: previous)
    }

    private var tabBar: UITabBar? {
        func find(_ view: UIView) -> UITabBar? { view as? UITabBar ?? view.subviews.lazy.compactMap(find).first }
        return find(window)
    }

    private func firstResponder(in view: UIView) -> UIResponder? {
        view.isFirstResponder ? view : view.subviews.lazy.compactMap(firstResponder).first
    }

    private func activate(_ label: String) async throws {
        func button() -> NSObject? {
            elements(in: window).first {
                $0.accessibilityLabel?.hasPrefix(label) == true && $0.accessibilityTraits.contains(.button)
            }
        }
        try await eventually("the \(label) button") { button() != nil }
        let target = try XCTUnwrap(button())
        XCTAssertTrue(target.accessibilityActivate(), "\(label) did not respond")
    }

    @discardableResult
    private func waitFor(_ label: String) async throws -> NSObject {
        try await eventually(label) { self.element(label) != nil }
        return try XCTUnwrap(element(label))
    }

    private func element(_ label: String) -> NSObject? {
        elements(in: window).first { $0.accessibilityLabel?.hasPrefix(label) == true }
    }

    private func elements(in root: NSObject) -> [NSObject] {
        var seen = Set<ObjectIdentifier>()
        func visit(_ object: NSObject) -> [NSObject] {
            guard seen.insert(ObjectIdentifier(object)).inserted else { return [] }
            if object.isAccessibilityElement { return [object] }
            if let children = object.accessibilityElements as? [NSObject], !children.isEmpty { return children.flatMap(visit) }
            let count = object.accessibilityElementCount()
            if count > 0, count < 1_000 {
                return (0..<count).compactMap { object.accessibilityElement(at: $0) as? NSObject }.flatMap(visit)
            }
            return (object as? UIView)?.subviews.flatMap(visit) ?? []
        }
        return visit(root)
    }

    private func eventually(_ expectation: String, _ predicate: () -> Bool) async throws {
        let deadline = ContinuousClock.now + .seconds(10)
        while !predicate(), ContinuousClock.now < deadline { try await Task.sleep(for: .milliseconds(20)) }
        let shown = elements(in: window).map { "\($0.accessibilityLabel ?? "-")=\($0.accessibilityValue ?? "")" }
        // Throwing ends the test here. Stopping an async test through continueAfterFailure can hang it.
        guard predicate() else { throw NotShown(description: "Expected \(expectation). Shown: \(shown)") }
    }
}

private struct NotShown: Error, CustomStringConvertible { let description: String }

private struct Weak<Value: AnyObject> {
    weak var value: Value?
    init(_ value: Value?) { self.value = value }
}

/// Keeps each call open until the test releases it.
private final class HeldService: ReferenceService {
    var signIns: [(Account?, (any Error)?) -> Void] = []
    var saves: [(KotlinBoolean?, (any Error)?) -> Void] = []

    func signIn(email: String, password: String, completionHandler: @escaping (Account?, (any Error)?) -> Void) {
        signIns.append(completionHandler)
    }

    func save(task: TaskItem, completionHandler: @escaping (KotlinBoolean?, (any Error)?) -> Void) {
        saves.append(completionHandler)
    }
}
