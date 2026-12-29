import notify
import XCTest

final class StackedAlertsUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        app.launchArguments = ["--stacked-alerts"]
    }

    func testTheUpperAlertWorksAfterTheLowerOneHasClosed() {
        for button in ["OK", "More", "Cancel"] {
            openBoth()
            notify_post("cobra.sample.close.Lower")
            answer("Upper", with: button)
        }
    }

    func testTheLowerAlertWorksAfterTheUpperOneHasClosed() {
        for button in ["OK", "More", "Cancel"] {
            openBoth()
            notify_post("cobra.sample.close.Upper")
            answer("Lower", with: button)
        }
    }

    func testTheUpperSheetKeepsItsTextAndClosesOnceAfterTheLowerOneHasClosed() {
        for (upper, lower, received) in [
            ("Over", "Sheet", "request Over"), ("Over", "Lower", "request Over"),
            ("Flow", "Sheet", "request Flow, dismissed Flow"),
        ] {
            openScreen()
            notify_post("cobra.sample.open.\(lower)")
            let below = lower == "Lower" ? app.alerts[lower] : app.buttons["Sheet Grabber"].firstMatch
            XCTAssertTrue(below.waitForExistence(timeout: 5), app.debugDescription)
            notify_post("cobra.sample.open.\(upper)")
            let draft = app.textViews[upper == "Flow" ? "Draft First" : "Draft Over"]
            XCTAssertTrue(draft.waitForExistence(timeout: 5), app.debugDescription)
            draft.tap()
            draft.typeText("Kept\n")
            shows("Kept", in: draft)
            notify_post("cobra.sample.close.\(lower)")
            // The sample adds a name once that one has come to rest directly over it. So the lower one has left, and
            // the upper one has left with it and returned.
            let returned = app.staticTexts["Directly over this: \(lower), \(upper)"]
            XCTAssertTrue(returned.waitForExistence(timeout: 15), app.debugDescription)
            XCTAssertTrue(draft.waitForExistence(timeout: 5), app.debugDescription)
            XCTAssertEqual(draft.value as? String, "Kept")
            draft.tap()
            draft.typeText(" and usable\n")
            shows("Kept and usable", in: draft)
            capture("\(upper) after \(lower) closed")

            let requests = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Presentations asked for: '")).firstMatch
            let asked = requests.label
            // One for each that was opened, and one for the return, unless UIKit has refused one.
            XCTAssertGreaterThanOrEqual(asked.split(separator: " ").last.flatMap { Int($0) } ?? 0, 3, asked)
            let grabbers = app.buttons.matching(identifier: "Sheet Grabber")
            XCTAssertEqual(grabbers.count, 1, app.debugDescription)
            grabbers.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
                .press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))
            XCTAssertTrue(app.staticTexts["Received: \(received)"].waitForExistence(timeout: 5), app.debugDescription)
            // It stays away for longer than the retries of the library last, and UIKit is not even asked to present
            // it again. Another alert then works, and each callback has run once.
            for _ in 0..<20 {
                XCTAssertFalse(draft.exists, app.debugDescription)
                Thread.sleep(forTimeInterval: 0.2)
            }
            XCTAssertTrue(app.staticTexts["Received: \(received)"].exists, app.debugDescription)
            XCTAssertEqual(requests.label, asked, app.debugDescription)
            notify_post("cobra.sample.open.Lower")
            let next = app.alerts["Lower"].buttons["OK"]
            XCTAssertTrue(next.waitForExistence(timeout: 5), app.debugDescription)
            next.tap()
            XCTAssertTrue(app.staticTexts["Received: \(received), OK Lower"].waitForExistence(timeout: 5), app.debugDescription)
        }
    }

    /// XCTest can read a field before what it has just typed is there.
    private func shows(_ text: String, in field: XCUIElement) {
        _ = XCTWaiter.wait(for: [expectation(for: NSPredicate(format: "value == %@", text), evaluatedWith: field)], timeout: 5)
        XCTAssertEqual(field.value as? String, text)
    }

    private func capture(_ name: String) {
        let frame = XCTAttachment(screenshot: app.screenshot())
        frame.name = name
        frame.lifetime = .keepAlways
        add(frame)
    }

    private func openScreen() {
        app.launch()
        XCTAssertTrue(app.staticTexts["Received: "].waitForExistence(timeout: 10), app.debugDescription)
    }

    private func openBoth() {
        openScreen()
        for name in ["Lower", "Upper"] {
            notify_post("cobra.sample.open.\(name)")
            XCTAssertTrue(app.alerts[name].waitForExistence(timeout: 5), app.debugDescription)
        }
    }

    /// The alert that is still wanted is the only one left, and its button runs its own callback once.
    private func answer(_ name: String, with button: String) {
        Thread.sleep(forTimeInterval: 2) // The change settles: an alert can leave and return meanwhile.
        XCTAssertTrue(app.alerts[name].exists, app.debugDescription)
        app.alerts[name].buttons[button].tap()
        XCTAssertTrue(app.staticTexts["Received: \(button) \(name)"].waitForExistence(timeout: 5), app.debugDescription)
        XCTAssertEqual(app.alerts.count, 0, app.debugDescription)
    }
}
