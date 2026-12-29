import XCTest

/// Where a form is while the keyboard is up.
final class KeyboardFormUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
    }

    func testATallFieldDoesNotMoveTheContentOfASheet() {
        openTallField(in: "sheet")
    }

    func testATallFieldDoesNotMoveTheContentOfAMediumSheet() {
        openTallField(in: "sheet", "--medium")
    }

    func testATallFieldLeavesTheBarOfAStepSheetInUse() {
        openTallField(in: "steps")
        closeStepSheet()
    }

    func testATallFieldLeavesTheBarOfAMediumStepSheetInUse() {
        openTallField(in: "steps", "--medium")
        closeStepSheet()
    }

    func testATallFieldLeavesTheBarOfAFullScreenStepFlowInUse() {
        openTallField(in: "full-screen")
        closeStepSheet()
    }

    func testALowFieldInASheetIsAboveTheKeyboard() {
        openLowField(in: "sheet")
    }

    func testALowFieldInAStepSheetIsAboveTheKeyboard() {
        openLowField(in: "steps")
    }

    /// The page comes from `createCobraUIContentController` and does nothing about the keyboard itself.
    func testAPageThatIgnoresTheKeyboardStillShowsItsLowField() {
        launch("page")
        let field = field("Field 1")
        XCTAssertTrue(field.waitForExistence(timeout: 20), app.debugDescription)
        let before = settledFrame(of: field)
        field.tap()
        let keyboard = keyboardFrame()
        let after = settledFrame(of: field)
        capture("page: field \(before) -> \(after), keyboard \(keyboard)")
        XCTAssertGreaterThan(before.maxY, keyboard.minY, "the keyboard would not have covered the field")
        XCTAssertLessThanOrEqual(after.maxY, keyboard.minY, "the keyboard covers the field")
    }

    /// The page ends at the keyboard itself, so it creates its controller with `OnFocusBehavior.DoNothing`.
    func testATallFieldDoesNotMoveAPageThatEndsAtTheKeyboard() {
        openTallField(in: "padded-page")
    }

    /// Focuses a field that is taller than the space above the keyboard.
    private func openTallField(in container: String, _ arguments: String...) {
        launch(container, ["--tall"] + arguments)
        let notes = field("Notes")
        XCTAssertTrue(notes.waitForExistence(timeout: 20), app.debugDescription)
        let before = contentTop(in: container)
        let covered = notes.frame.maxY
        capture("\(container) \(arguments) before: content at \(before)")
        notes.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 40, dy: 40)).tap()
        let keyboard = keyboardFrame()
        let end = settledFrame(of: app.staticTexts["End of the form"])
        let after = contentTop(in: container)
        capture("\(container) \(arguments) after: content at \(after), end \(end), keyboard \(keyboard)")
        // The later checks, also those of a step sheet's bar, say something of their own.
        continueAfterFailure = true
        XCTAssertGreaterThan(covered, keyboard.minY, "the keyboard would not have covered the field")
        XCTAssertEqual(after, before, accuracy: 0.05, "the content moved")
        XCTAssertLessThanOrEqual(end.maxY, keyboard.minY, "the keyboard covers the end of the content")
        XCTAssertLessThan(keyboard.minY - end.maxY, end.height, "there is an empty strip above the keyboard")
    }

    /// Focuses the lowest field on screen.
    private func openLowField(in container: String) {
        launch(container)
        XCTAssertTrue(field("Field 1").waitForExistence(timeout: 20), app.debugDescription)
        let end = settledFrame(of: app.staticTexts["End of the form"])
        let fields = (1...20).map { "Field \($0)" }
        guard let low = fields.last(where: { field($0).exists && field($0).frame.maxY <= end.minY }) else {
            return XCTFail("there is no whole field on screen: \(app.debugDescription)")
        }
        let before = field(low).frame
        field(low).tap()
        let keyboard = keyboardFrame()
        let after = settledFrame(of: field(low))
        capture("\(container): \(low) \(before) -> \(after), keyboard \(keyboard)")
        XCTAssertGreaterThan(before.maxY, keyboard.minY, "the keyboard would not have covered the field")
        XCTAssertLessThanOrEqual(after.maxY, keyboard.minY, "the keyboard covers the field")
        // A frame ends where the form's visible part ends.
        XCTAssertGreaterThanOrEqual(after.height, before.height - 0.5, "a part of the field is scrolled away")
    }

    private func closeStepSheet() {
        let bar = app.navigationBars["Form"]
        XCTAssertGreaterThanOrEqual(app.staticTexts["Start of the form"].frame.minY, bar.frame.maxY,
                                    "the content is under the bar")
        XCTAssertTrue(bar.buttons["Close"].isHittable, app.debugDescription)
        bar.buttons["Close"].tap()
        XCTAssertTrue(app.staticTexts["The form is closed"].waitForExistence(timeout: 10), app.debugDescription)
    }

    private func launch(_ container: String, _ arguments: [String] = []) {
        app.launchArguments = ["--keyboard-form", container] + arguments
        app.launch()
    }

    private func field(_ label: String) -> XCUIElement {
        app.textViews.matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    /// Where the content begins below the top of the sheet's grabber, in heights of the grabber. A medium sheet moves up
    /// with the keyboard, and iOS 26 draws it a little smaller before that. A full-screen flow and a page have no
    /// grabber and stay where they are, so their content is measured from the top of the screen, in points.
    private func contentTop(in container: String) -> CGFloat {
        let start = settledFrame(of: app.staticTexts["Start of the form"])
        if ["full-screen", "padded-page"].contains(container) { return start.minY }
        let grabber = settledFrame(of: app.buttons["Sheet Grabber"].firstMatch)
        return (start.minY - grabber.minY) / grabber.height
    }

    /// The whole keyboard. The frame of `app.keyboards` leaves out the row of suggestions.
    private func keyboardFrame() -> CGRect {
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10), app.debugDescription)
        return settledFrame(of: app.otherElements["inputView"].firstMatch)
    }

    /// The frame once three reads in a row agree.
    private func settledFrame(of element: XCUIElement) -> CGRect {
        var frame = CGRect.null
        var same = 0
        let settled = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            guard element.exists else { return false }
            let next = element.frame
            same = next == frame ? same + 1 : 0
            frame = next
            return same == 2
        }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [settled], timeout: 20), .completed, app.debugDescription)
        return frame
    }

    private func capture(_ name: String) {
        print("KEYBOARD FORM \(name)")
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
