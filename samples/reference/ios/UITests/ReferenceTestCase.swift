import XCTest

/// Drives the app the way a person would. Labels are the ones a screen reader speaks.
class ReferenceTestCase: XCTestCase {
    let app = XCUIApplication()

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
    }

    func launch(serviceDelayMilliseconds: Int = 300, appearance: String? = nil) {
        app.launchArguments += ["-ServiceDelayMilliseconds", "\(serviceDelayMilliseconds)"]
        if let appearance { app.launchArguments += ["-Appearance", appearance] }
        app.launch()
    }

    func signIn(_ email: String = "alex@example.com", _ password: String = "garden-42") {
        replaceText(in: field("Email"), with: email)
        replaceText(in: field("Password"), with: password)
        tapRevealed(app.buttons["Sign in"])
    }

    func signOut() {
        app.tabBars.buttons["Account"].tap()
        app.buttons["Sign out"].tap()
        assertShown(app.buttons["Sign in"])
    }

    func openTask(_ title: String = "Water the garden") {
        let row = self.row(title)
        assertShown(row)
        row.tap()
        assertShown(app.buttons["Edit"])
    }

    func openEditor() {
        openTask()
        app.buttons["Edit"].tap()
        assertShown(field("Title"))
    }

    func field(_ label: String) -> XCUIElement { app.textViews[label] }

    func row(_ title: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "\(title), Due ")).firstMatch
    }

    func text(_ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    var backButton: XCUIElement { app.navigationBars.buttons["BackButton"] }

    func replaceText(in field: XCUIElement, with text: String) {
        assertShown(field)
        field.tap()
        let existing = (field.value as? String ?? "").count
        if existing > 0 {
            field.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.8)).tap()
            field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: existing))
        }
        field.typeText(text)
    }

    /// Scrolls the form until the control is clear of the keyboard, as a person would.
    func tapRevealed(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        reveal(element, file: file, line: line)
        element.tap()
    }

    func reveal(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        // A control that is wholly under the keyboard is not found until the form is scrolled.
        _ = element.waitForExistence(timeout: 2)
        for _ in 0..<6 where !isClearOfKeyboard(element) {
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.45))
            start.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.2)))
        }
        XCTAssertTrue(isClearOfKeyboard(element), "\(element) stays under the keyboard", file: file, line: line)
    }

    /// Taps the margin beside the fields.
    func closeKeyboard() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.3)).tap()
        assertGone(app.keyboards.firstMatch)
    }

    func isClearOfKeyboard(_ element: XCUIElement) -> Bool {
        // The control can leave the screen between two questions, so ask once.
        guard element.exists, let frame = try? element.snapshot().frame, !frame.isEmpty else { return false }
        let keyboard = app.keyboards.firstMatch.frameOrZero
        let limit = keyboard.isEmpty ? app.frame.maxY : keyboard.minY
        return frame.maxY <= limit && frame.minY >= app.navigationBars.firstMatch.frameOrZero.maxY
    }

    func assertShown(_ element: XCUIElement, timeout: TimeInterval = 10, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: timeout), app.debugDescription, file: file, line: line)
    }

    func assertGone(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForNonExistence(timeout: 10), app.debugDescription, file: file, line: line)
    }

    func capture(_ name: String) { keep(XCUIScreen.main.screenshot(), name) }

    func keep(_ screenshot: XCUIScreenshot, _ name: String) {
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    static let signInError = "That email and password do not match. Check them and try again."
    static let saveError = "The task was not saved. Check the title and try again."
}

private extension XCUIElement {
    var frameOrZero: CGRect { exists ? frame : .zero }
}
