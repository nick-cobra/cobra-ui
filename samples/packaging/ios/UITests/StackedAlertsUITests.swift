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

    private func openBoth() {
        app.launch()
        XCTAssertTrue(app.staticTexts["Received: "].waitForExistence(timeout: 10), app.debugDescription)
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
