import ReferenceShared
import SwiftUI
import UIKit
import XCTest
@testable import ReferenceApp

/// Hosted in the app: a running sign-in or save survives a rebuilt root view, and its result is applied once.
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

    func testRemountingDuringASaveShowsTheNewTitleInTheListOnce() async throws {
        let form = try await saveChangedTask()
        try await remount()
        try await waitFor("Water the garden")
        XCTAssertNil(element("Title"), "The tabs start again at their first pages")

        service.saves[0](KotlinBoolean(bool: true), nil)
        try await waitFor("Water the balcony")
        XCTAssertNil(element("Water the garden"))
        XCTAssertTrue(form.isSaved)
        XCTAssertEqual(service.saves.count, 1)
    }

    func testRemountingBeforeAFailedSaveKeepsWhatWasTypedAndTheError() async throws {
        let form = try await saveChangedTask()
        try await remount()
        try await waitFor("Water the garden")
        XCTAssertTrue(form.isSaving)
        service.saves[0](KotlinBoolean(bool: false), nil)
        try await eventually("the save to fail") { form.isSaving == false }
        XCTAssertNotNil(element("Water the garden"), "The list keeps the title that was not replaced")
        XCTAssertNil(element("Water the balcony"))

        try await openEditor()
        try await waitFor("The task was not saved.")
        let title = try await waitFor("Title")
        XCTAssertEqual(title.accessibilityValue, "Water the balcony")
        let notes = try await waitFor("Notes")
        XCTAssertEqual(notes.accessibilityValue, "Kept notes")

        try await activate("Save")
        try await waitFor("Saving")
        service.saves[1](KotlinBoolean(bool: true), nil)
        try await waitFor("Edit")
        try await waitFor("Water the balcony")
        XCTAssertEqual(service.saves.count, 2)
    }

    /// Signs in, opens a changed form and starts its save.
    @discardableResult
    private func saveChangedTask() async throws -> TaskForm {
        try await activate("Sign in")
        service.signIns[0](heldAccount, nil)
        try await waitFor("Water the garden")
        // The session keeps a changed form, so the page that opens later shows this one.
        let form = try XCTUnwrap(state.currentSession).edit(taskId: "one")
        form.title = "Water the balcony"
        form.notes = "Kept notes"
        try await openEditor()
        try await activate("Save")
        try await waitFor("Saving")
        XCTAssertTrue(form.isSaving)
        return form
    }

    private let heldAccount = Account(email: "alex@example.com", tasks: [
        TaskItem(id: "one", title: "Water the garden", notes: "Start with the tomatoes.",
                 dueDate: Kotlinx_datetimeLocalDate(year: 2027, month: 3, day: 12)),
        TaskItem(id: "two", title: "Book the hall", notes: "",
                 dueDate: Kotlinx_datetimeLocalDate(year: 2027, month: 3, day: 18))
    ])

    private func mount() { window.rootViewController = UIHostingController(rootView: ReferenceRootView(state: state)) }

    private func remount() async throws {
        let before = Weak(window.rootViewController)
        mount()
        XCTAssertFalse(window.rootViewController === before.value)
        // Until then the old screens could answer for the new ones.
        try await eventually("the old screens to go") { before.value == nil }
    }

    /// `CobraTabStacks` opens nothing while a page moves, so Edit is pressed only when the detail has arrived.
    private func openEditor() async throws {
        try await activate("Water the garden")
        try await eventually("the detail to settle") {
            guard let stack = self.stack(in: self.window.rootViewController) else { return false }
            return stack.topViewController?.title == "Task detail" && stack.transitionCoordinator == nil
        }
        try await activate("Edit")
    }

    private func stack(in controller: UIViewController?) -> UINavigationController? {
        if let stack = controller as? UINavigationController, stack.viewControllers.first?.title == "Tasks" { return stack }
        return controller?.children.lazy.compactMap(stack).first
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
