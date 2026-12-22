import XCTest

/// Holds the real Back button, which on an ordinary screen opens UIKit's list of earlier screens.
final class GuardedBackUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testHoldingBackAsksTheGuardOnceAndKeepsARefusedForm() { eachBridge(refusedFormStays) }

    func testHoldingBackGoesBackOneScreenWhenLeavingIsAllowed() { eachBridge(allowedFormGoesBackOnce) }

    func testHoldingBackOpensNoListOnAGuardedScreenAndUIKitsListBelowIt() { eachBridge(listOpensOnlyBelow) }

    func testRemovingTheBridgeGivesHoldingBackItsListAgain() {
        eachBridge { self.listReturns(after: "Remove bridge") }
    }

    func testRetiringTheBridgeGivesHoldingBackItsListAgain() {
        launch([])
        listReturns(after: "Retire bridge")
    }

    private func eachBridge(_ check: () -> Void) {
        for arguments in [[], ["--child-bridge"]] {
            XCTContext.runActivity(named: arguments.first ?? "--system-bridge") { _ in
                launch(arguments)
                check()
            }
        }
    }

    private func refusedFormStays() {
        let note = app.textFields["Note"]
        note.tap()
        note.typeText("Half-finished")
        capture("form before holding Back")
        back.press(forDuration: 1.5)
        assertShown(app.staticTexts["Asked: 1"])
        Thread.sleep(forTimeInterval: 1) // A second question or a late move would arrive meanwhile.
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
        XCTAssertTrue(app.navigationBars["Form"].exists, app.debugDescription)
        XCTAssertEqual(note.value as? String, "Half-finished")
        XCTAssertTrue(app.staticTexts["Outcomes: "].exists, app.debugDescription)
        capture("form after holding Back")
        // A tap still asks as before.
        back.tap()
        assertShown(app.staticTexts["Asked: 2"])
    }

    private func allowedFormGoesBackOnce() {
        app.buttons["Allow Back"].tap()
        back.press(forDuration: 1.5)
        assertShown(app.navigationBars["Tasks"])
        assertShown(app.staticTexts["Outcomes: accepted, committed Tasks"])
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
    }

    private func listOpensOnlyBelow() {
        holdBackAndSlideOff()
        Thread.sleep(forTimeInterval: 1)
        XCTAssertFalse(row("Lists").exists, app.debugDescription)
        XCTAssertTrue(app.staticTexts["Asked: 0"].exists, "Sliding off the button cancels it")
        app.buttons["Allow Back"].tap()
        back.tap()
        assertShown(app.navigationBars["Tasks"])
        holdBackAndSlideOff()
        assertShown(row("Lists"))
        capture("list on the screen without a bridge")
    }

    private func listReturns(after change: String) {
        // The bridge must have turned the list off before it can give it back.
        back.press(forDuration: 1.5)
        assertShown(app.staticTexts["Asked: 1"])
        app.buttons[change].tap()
        holdBackAndSlideOff()
        assertShown(row("Lists"))
        capture("list after \(change)")
        row("Lists").tap()
        assertShown(app.navigationBars["Lists"])
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
    }

    private var back: XCUIElement { app.navigationBars.buttons.firstMatch }

    private func row(_ title: String) -> XCUIElement { app.collectionViews.buttons[title] }

    /// Lifting elsewhere leaves the list open, so that it can be read.
    private func holdBackAndSlideOff() {
        back.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .press(forDuration: 1.5, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.8)))
    }

    private func launch(_ arguments: [String]) {
        app.launchArguments = ["--guarded-back"] + arguments
        app.launch()
        assertShown(app.navigationBars["Form"])
        assertShown(app.staticTexts["Asked: 0"])
    }

    private func assertShown(_ element: XCUIElement, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), app.debugDescription, line: line)
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
