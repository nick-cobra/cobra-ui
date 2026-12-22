import XCTest

final class ShellTrialUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testShellShowsWhatKotlinDescribesAndFollowsThePageButtons() {
        let app = launchTrial()
        let plan = app.tabBars.buttons["Plan"]
        let updates = app.tabBars.buttons["Updates"]
        XCTAssertTrue(plan.waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertTrue(plan.isSelected)
        XCTAssertTrue(updates.exists)
        XCTAssertTrue(app.navigationBars["Weekly plan"].exists, app.debugDescription)
        let save = app.navigationBars.buttons["Save"]
        XCTAssertTrue(save.isEnabled)
        XCTAssertTrue(app.textViews["Session note"].exists, app.debugDescription)
        XCTAssertTrue((updates.value as? String ?? "").contains("3"), "\(String(describing: updates.value))")

        save.tap()
        XCTAssertTrue(app.staticTexts["Save calls: 1"].waitForExistence(timeout: 5))
        app.buttons["Change title"].tap()
        XCTAssertTrue(app.navigationBars["Changed plan"].waitForExistence(timeout: 5))
        app.buttons["Add to badge"].tap()
        XCTAssertTrue(waitUntil { (updates.value as? String ?? "").contains("4") })
        app.buttons["Toggle enabled"].tap()
        XCTAssertTrue(waitUntil { !save.isEnabled })
        capture("action-disabled")
        app.buttons["Toggle enabled"].tap()
        XCTAssertTrue(waitUntil { save.isEnabled })
        app.buttons["Toggle busy"].tap()
        XCTAssertTrue(app.navigationBars.activityIndicators["Save"].waitForExistence(timeout: 5), app.debugDescription)
        capture("action-busy")
        app.buttons["Toggle busy"].tap()
        XCTAssertTrue(waitUntil { save.exists && save.isEnabled })
        XCTAssertTrue(app.staticTexts["Save calls: 1"].exists)

        updates.tap()
        XCTAssertTrue(app.navigationBars["Updates"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Example update 1"].exists)
        capture("second-tab")
        plan.tap()
        XCTAssertTrue(app.navigationBars["Changed plan"].waitForExistence(timeout: 5))

        let note = app.textViews["Session note"]
        note.tap()
        note.typeText("Example")
        XCTAssertTrue(waitUntil { (note.value as? String ?? "").contains("Example") })
        capture("typing")
    }

    func testCaptureThePageAtTheTopAndScrolled() {
        print("SHELL_TRIAL_REDUCE_TRANSPARENCY \(UIAccessibility.isReduceTransparencyEnabled)")
        for (background, arguments) in [("gradient", []), ("solid", ["--shell-trial-solid"])] {
            let app = launchTrial(arguments)
            XCTAssertTrue(app.navigationBars["Weekly plan"].waitForExistence(timeout: 10))
            XCTAssertTrue(app.staticTexts["Save calls: 0"].waitForExistence(timeout: 10))
            capture("\(background)-top")
            app.swipeUp(velocity: .slow)
            XCTAssertTrue(waitUntil { !app.textViews["Session note"].isHittable })
            capture("\(background)-scrolled")
            app.terminate()
        }
    }

    private func launchTrial(_ arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication(bundleIdentifier: "cobra.sample")
        app.launchArguments = ["--shell-trial"] + arguments
        app.launch()
        return app
    }

    private func capture(_ name: String) {
        let frame = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        frame.name = name
        frame.lifetime = .keepAlways
        add(frame)
    }

    private func waitUntil(_ predicate: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(5)
        while !predicate(), Date() < deadline { RunLoop.current.run(until: Date().addingTimeInterval(0.05)) }
        return predicate()
    }
}
