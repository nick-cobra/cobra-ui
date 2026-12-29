import XCTest

/// AC3 & visual captures for `ShortSetup` launched with `--toolbar`.
final class ShortSetupToolbarUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample.short")
    private var note: XCUIElement { app.textFields.firstMatch.exists ? app.textFields.firstMatch : app.textViews.firstMatch }
    private var back: XCUIElement { app.navigationBars.buttons.firstMatch }

    override func setUp() {
        continueAfterFailure = false
    }

    /// AC3: bar shows the buttons of the visible page after opening a second page, Back,
    /// a cancelled interactive swipe back on a clean editor, a change of tab and back, and a finished swipe back.
    func testTheBarShowsTheButtonsOfTheVisiblePageAfterEveryMove() {
        launchApp(observePop: true)

        // Initial root page: Recipes has "Add" (SF Symbol, single accessibility element), not "Save".
        assertShown(app.navigationBars.buttons["Add"], "root Recipes bar button")
        let navAddMatches = app.navigationBars.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Add"))
        XCTAssertEqual(navAddMatches.count, 1, "symbol action Add must expose exactly one accessibility element")
        XCTAssertTrue(navAddMatches.firstMatch.isEnabled)
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)

        // 1. Opening a second page shows Save (disabled, single accessibility element), not Add.
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        let saveButton = app.navigationBars.buttons["Save"]
        assertShown(saveButton, "opened page Save button")
        let navSaveMatches = app.navigationBars.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Save"))
        XCTAssertEqual(navSaveMatches.count, 1, "disabled Save must expose exactly one accessibility element in the navigation bar")
        XCTAssertFalse(saveButton.isEnabled, "Save starts disabled while note is empty")
        XCTAssertFalse(app.navigationBars.buttons["Add"].exists)

        // 2. Tapping Back returns to Recipes with Add, not Save.
        back.tap()
        assertShown(app.navigationBars["Recipes"])
        assertShown(app.navigationBars.buttons["Add"], "after Back tap")
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)

        // 3. Re-open a clean editor (mayClose == true), start an interactive swipe back and cancel it.
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        assertShown(saveButton, "clean editor Save button")
        XCTAssertFalse(saveButton.isEnabled, "clean editor starts with Save disabled")
        let popObserver = app.otherElements["interactive-pop-observer"]
        assertShown(popObserver, "interactive pop observer on clean editor")
        XCTAssertEqual(popObserver.value as? String, "started=0,cancelled=0")

        swipeBack(to: 0.25)
        XCTAssertTrue(
            waitUntil { (popObserver.value as? String) == "started=1,cancelled=1" },
            "clean editor swipe must genuinely start and cancel an interactive pop transition (got \(String(describing: popObserver.value)))"
        )
        assertShown(app.navigationBars["Apple cake"], "stayed after cancelled interactive swipe")
        XCTAssertTrue(saveButton.exists && !saveButton.isEnabled, "Save stays shown after cancelled interactive swipe")
        XCTAssertFalse(app.navigationBars.buttons["Add"].exists)

        // 4. Type note -> Save becomes enabled (still single accessibility element); switch to Settings tab (About) and back (Apple cake + Save).
        note.tap()
        note.typeText("More")
        XCTAssertTrue(waitUntil { saveButton.exists && saveButton.isEnabled }, "Save enables once text is entered")
        XCTAssertEqual(navSaveMatches.count, 1, "enabled Save must expose exactly one accessibility element in the navigation bar")
        note.typeText("\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 5))

        tab("Settings").tap()
        assertShown(app.navigationBars["Settings"])
        assertShown(app.navigationBars.buttons["About"], "Settings tab button")
        let navAboutMatches = app.navigationBars.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "About"))
        XCTAssertEqual(navAboutMatches.count, 1, "symbol action About must expose exactly one accessibility element")
        XCTAssertTrue(navAboutMatches.firstMatch.isEnabled)
        XCTAssertFalse(app.navigationBars.buttons["Save"].exists)
        XCTAssertFalse(app.navigationBars.buttons["Add"].exists)

        tab("Recipes").tap()
        assertShown(app.navigationBars["Apple cake"], "returned to Recipes tab")
        XCTAssertTrue(saveButton.waitForExistence(timeout: 5) && saveButton.isEnabled, "Save returns with tab")
        XCTAssertFalse(app.navigationBars.buttons["About"].exists)

        // Tap Save -> enters busy state (sole accessibility element with label Save, value Saving, disabled),
        // cancel saving -> restores idle enabled state (still single accessibility element with empty value), then save and finish.
        saveButton.tap()
        let busySaveMatches = app.navigationBars.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Save"))
        XCTAssertTrue(
            waitUntil {
                busySaveMatches.count == 1
                    && (busySaveMatches.firstMatch.value as? String) == "Saving"
                    && !busySaveMatches.firstMatch.isEnabled
            },
            "Save should expose exactly one busy accessibility element with value Saving and disabled state\n\(app.debugDescription)"
        )
        assertShown(app.buttons["Cancel saving"])
        app.buttons["Cancel saving"].tap()
        XCTAssertTrue(
            waitUntil {
                busySaveMatches.count == 1
                    && busySaveMatches.firstMatch.isEnabled
                    && ((busySaveMatches.firstMatch.value as? String) ?? "").isEmpty
            },
            "Restored idle Save should expose exactly one enabled accessibility element with no busy value\n\(app.debugDescription)"
        )
        saveButton.tap()
        XCTAssertTrue(
            waitUntil {
                busySaveMatches.count == 1
                    && (busySaveMatches.firstMatch.value as? String) == "Saving"
                    && !busySaveMatches.firstMatch.isEnabled
            }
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
        launchApp(observePop: false)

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
        let busySave = app.navigationBars.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Save"))
        XCTAssertTrue(waitUntil {
            busySave.count == 1 && (busySave.firstMatch.value as? String) == "Saving" && !busySave.firstMatch.isEnabled
        })
        take("toolbar-busy")
    }

    private func launchApp(observePop: Bool) {
        app.launchArguments = observePop ? ["--toolbar", "--observe-pop"] : ["--toolbar"]
        app.launch()
        assertShown(app.navigationBars["Recipes"])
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
