import XCTest

/// AC3 & visual captures for `ShortSetup` launched with `--toolbar`.
final class ShortSetupToolbarUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample.short")
    private var note: XCUIElement { app.textFields.firstMatch.exists ? app.textFields.firstMatch : app.textViews.firstMatch }
    private var back: XCUIElement { app.navigationBars.buttons.firstMatch }

    override func setUp() {
        continueAfterFailure = false
        app.launchArguments = ["--toolbar"]
        app.launch()
        assertShown(app.navigationBars["Recipes"])
    }

    /// AC3: bar shows the buttons of the visible page after opening a second page, Back,
    /// a finished swipe back, a cancelled swipe back, and a change of tab and back.
    func testTheBarShowsTheButtonsOfTheVisiblePageAfterEveryMove() {
        // Initial root page: Recipes has "Add", not "Save".
        assertShown(app.navigationBars.buttons["Add"], "root Recipes bar button")
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)

        // 1. Opening a second page shows Save (disabled), not Add.
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        let saveButton = app.navigationBars.buttons["Save"]
        assertShown(saveButton, "opened page Save button")
        XCTAssertFalse(saveButton.isEnabled, "Save starts disabled while note is empty")
        XCTAssertFalse(app.navigationBars.buttons["Add"].exists)

        // 2. Tapping Back returns to Recipes with Add, not Save.
        back.tap()
        assertShown(app.navigationBars["Recipes"])
        assertShown(app.navigationBars.buttons["Add"], "after Back tap")
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)

        // 3. Re-open, type note -> Save becomes enabled; cancelled swipe back keeps Apple cake and Save.
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        note.tap()
        note.typeText("More")
        XCTAssertTrue(waitUntil { saveButton.exists && saveButton.isEnabled }, "Save enables once text is entered")

        swipeBack(to: 0.15)
        XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
        assertShown(app.navigationBars["Apple cake"], "stayed after cancelled swipe")
        XCTAssertTrue(saveButton.exists && saveButton.isEnabled, "Save stays shown after cancelled swipe")
        XCTAssertFalse(app.navigationBars.buttons["Add"].exists)

        // 4. Switch to Settings tab and back: Settings shows About, returning shows Apple cake and Save.
        note.typeText("\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 5))
        tab("Settings").tap()
        assertShown(app.navigationBars["Settings"])
        assertShown(app.navigationBars.buttons["About"], "Settings tab button")
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)
        XCTAssertFalse(app.navigationBars.buttons["Add"].exists)

        tab("Recipes").tap()
        assertShown(app.navigationBars["Apple cake"], "returned to Recipes tab")
        XCTAssertTrue(saveButton.waitForExistence(timeout: 5) && saveButton.isEnabled, "Save returns with tab")
        XCTAssertFalse(app.navigationBars.buttons["About"].exists)

        // Tap Save -> enters busy state (spinner with label Save, value Saving, not enabled), then finish saving.
        saveButton.tap()
        let busySave = app.navigationBars.descendants(matching: .any)["Save"]
        XCTAssertTrue(
            waitUntil { busySave.exists && (busySave.value as? String) == "Saving" && !busySave.isEnabled },
            "Save should show busy spinner with value Saving and disabled state\n\(app.debugDescription)"
        )
        assertShown(app.buttons["Finish saving"])
        app.buttons["Finish saving"].tap()
        assertShown(app.navigationBars["Recipes"])
        assertShown(app.navigationBars.buttons["Add"], "after finishing save")
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)

        // 5. Open a clean page and finish a swipe back -> Recipes bar shows Add, not Save.
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        assertShown(app.navigationBars.buttons["Save"])
        swipeBack(to: 0.9)
        assertShown(app.navigationBars["Recipes"], "after finished swipe back")
        assertShown(app.navigationBars.buttons["Add"], "Add returns after finished swipe back")
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)
    }

    /// Captures the toolbar page in disabled, enabled, and busy states for visual review.
    func testCaptureToolbarSaveStates() {
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        let saveButton = app.navigationBars.buttons["Save"]
        assertShown(saveButton)
        XCTAssertFalse(saveButton.isEnabled)
        take("toolbar-disabled")

        note.tap()
        note.typeText("Fresh apples")
        note.typeText("\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 5))
        XCTAssertTrue(waitUntil { saveButton.exists && saveButton.isEnabled })
        take("toolbar-enabled")

        saveButton.tap()
        let busySave = app.navigationBars.descendants(matching: .any)["Save"]
        XCTAssertTrue(waitUntil { busySave.exists && (busySave.value as? String) == "Saving" && !busySave.isEnabled })
        take("toolbar-busy")
    }

    private func tab(_ name: String) -> XCUIElement { app.tabBars.buttons[name].firstMatch }

    private func swipeBack(to end: CGFloat) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.005, dy: 0.5))
        start.press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: end, dy: 0.5)),
                    withVelocity: .slow, thenHoldForDuration: 0.5)
    }

    private func assertShown(_ element: XCUIElement, _ why: String = "", line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), "\(why)\n\(app.debugDescription)", line: line)
    }

    private func waitUntil(_ predicate: () -> Bool) -> Bool {
        let deadline = DispatchTime.now() + .seconds(8)
        while !predicate(), DispatchTime.now() < deadline {
            RunLoop.current.run(until: Date().addingTimeInterval(0.05))
        }
        return predicate()
    }

    private func take(_ name: String) {
        let picture = XCTAttachment(screenshot: app.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
