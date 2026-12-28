import XCTest

/// The short setup with real fingers: the app's Swift is only `ShortSetup.swift`.
final class ShortSetupUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample.short")
    private var note: XCUIElement { app.textFields.firstMatch.exists ? app.textFields.firstMatch : app.textViews.firstMatch }
    private var back: XCUIElement { app.navigationBars.buttons.firstMatch }

    override func setUp() {
        continueAfterFailure = false
        app.launch()
        assertShown(app.navigationBars["Recipes"])
    }

    func testEveryKindOfBackAsksAndKeepsTheText() {
        take("first tab")
        openNote()
        take("opened page")
        for (name, goBack) in [("tap", { self.back.tap() }), ("hold", { self.back.press(forDuration: 1.5) }),
                               ("swipe", { self.swipeBack(to: 0.9) })] {
            goBack()
            assertShown(app.alerts["Discard your note?"], name)
            if name == "tap" { take("question") }
            app.alerts.buttons["Keep editing"].tap()
            assertStays(name)
        }
        back.tap()
        assertShown(app.alerts.firstMatch)
        app.alerts.buttons["Discard"].tap()
        assertShown(app.navigationBars["Recipes"])
        XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
    }

    func testASwipeThatIsTakenBackAsksNothing() {
        openNote()
        // UIKit takes a short swipe that rests as one that the person took back.
        swipeBack(to: 0.15)
        XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
        assertStays("taken back")
    }

    func testAPageWithoutChangesClosesAtOnce() {
        for goBack in [{ self.back.tap() }, { self.swipeBack(to: 0.9) }] {
            app.staticTexts["Apple cake"].firstMatch.tap()
            assertShown(app.navigationBars["Apple cake"])
            goBack()
            assertShown(app.navigationBars["Recipes"])
            XCTAssertFalse(app.alerts.firstMatch.exists)
        }
    }

    func testSaveClosesThePageAndTheOtherTabKeepsIt() {
        openNote()
        // The keyboard covers the tabs.
        note.typeText("\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 5))
        tab("Settings").tap()
        assertShown(app.navigationBars["Settings"])
        take("second tab")
        tab("Recipes").tap()
        assertStays("after the other tab")
        app.buttons["Save"].tap()
        assertShown(app.navigationBars["Recipes"])
        XCTAssertFalse(app.alerts.firstMatch.waitForExistence(timeout: 1))
    }

    private func openNote() {
        app.staticTexts["Apple cake"].firstMatch.tap()
        assertShown(app.navigationBars["Apple cake"])
        note.tap()
        note.typeText("More")
    }

    private func tab(_ name: String) -> XCUIElement { app.tabBars.buttons[name].firstMatch }

    private func swipeBack(to end: CGFloat) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.005, dy: 0.5))
        start.press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: end, dy: 0.5)),
                    withVelocity: .slow, thenHoldForDuration: 0.5)
    }

    private func assertStays(_ why: String) {
        XCTAssertTrue(app.navigationBars["Apple cake"].waitForExistence(timeout: 5), why)
        XCTAssertEqual(note.value as? String, "More", why)
    }

    private func assertShown(_ element: XCUIElement, _ why: String = "", line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), "\(why)\n\(app.debugDescription)", line: line)
    }

    private func take(_ name: String) {
        let picture = XCTAttachment(screenshot: app.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
