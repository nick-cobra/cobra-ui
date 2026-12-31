import UIKit
import XCTest

/// Holds the real Back button, which on an ordinary screen opens UIKit's list of earlier screens.
final class GuardedBackUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        print("VoiceOver is \(UIAccessibility.isVoiceOverRunning ? "on" : "off")")
    }

    func testHoldingBackAsksTheGuardOnceAndKeepsARefusedForm() { eachBridge(refusedFormStays) }

    func testHoldingBackDuringASaveKeepsTheFormWithoutAQuestion() { eachBridge(savingFormStays) }

    func testHoldingBackGoesBackOneScreenWhenLeavingIsAllowed() { eachBridge(allowedFormGoesBackOnce) }

    func testHoldingBackOpensNoListOnAGuardedScreenAndUIKitsListBelowIt() { eachBridge(listOpensOnlyBelow) }

    func testHoldingBackAboveAFormWithTheSystemBridgeGoesBackOneScreen() {
        launch([])
        screenAboveGoesBackOnce()
    }

    func testHoldingBackAboveAFormWithTheChildBridgeGoesBackOneScreen() {
        launch(["--child-bridge"])
        screenAboveGoesBackOnce()
    }

    func testRemovingTheSystemBridgeOfTheFormGivesTheScreenAboveItsList() {
        launch([])
        listReturnsAbove(after: "Remove bridge")
    }

    func testRetiringTheSystemBridgeOfTheFormGivesTheScreenAboveItsList() {
        launch([])
        listReturnsAbove(after: "Retire bridge")
    }

    func testRemovingTheChildBridgeOfTheFormGivesTheScreenAboveItsList() {
        launch(["--child-bridge"])
        listReturnsAbove(after: "Remove bridge")
    }

    func testHoldingBackTwoScreensAboveTheGuardedOneGoesBackOneByOne() { eachBridge(twoScreensAboveGoBackOneByOne) }

    func testAMenuAboveTheGuardedScreenOpensWhileTheListIsOff() { eachBridge(menuAboveOpens) }

    func testAStackWithoutABridgeKeepsTheListOnEveryScreen() {
        launch(["--no-bridge"])
        holdBackAndSlideOff()
        assertShown(row("Lists"))
        XCTAssertTrue(row("Tasks").exists, app.debugDescription)
        row("Tasks").tap()
        assertShown(app.navigationBars["Tasks"])
        launch(["--no-bridge"])
        app.buttons["Open details"].tap()
        assertShown(app.navigationBars["Details"])
        holdBackAndSlideOff()
        for title in ["Form", "Tasks", "Lists"] { assertShown(row(title)) }
        capture("list in a stack without a bridge")
    }

    func testTheFormsOwnMenuOpensAfterBackWasTouched() { eachBridge(formsMenuOpens) }

    func testRemovingTheBridgeGivesHoldingBackItsListAgain() {
        eachBridge { self.listReturns(after: "Remove bridge") }
    }

    func testATapGoesBackOnceTheBridgeIsRemoved() { eachBridge(tapGoesBackWithoutBridge) }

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
        typeNote()
        capture("form before holding Back")
        back.press(forDuration: 1.5)
        assertShown(question)
        capture("question after holding Back")
        question.buttons["Keep editing"].tap()
        assertFormStays(asked: 1)
        capture("form after holding Back")
        // A tap still asks as before.
        back.tap()
        assertShown(question)
        question.buttons["Keep editing"].tap()
        assertFormStays(asked: 2)
    }

    private func savingFormStays() {
        typeNote()
        app.buttons["Start saving"].tap()
        back.press(forDuration: 1.5)
        assertShown(app.staticTexts["Asked: 1"])
        assertFormStays(asked: 1)
    }

    private func assertFormStays(asked: Int, line: UInt = #line) {
        Thread.sleep(forTimeInterval: 1) // A second question or a late move would arrive meanwhile.
        XCTAssertFalse(app.alerts.firstMatch.exists, app.debugDescription, line: line)
        XCTAssertTrue(app.staticTexts["Asked: \(asked)"].exists, app.debugDescription, line: line)
        XCTAssertTrue(app.staticTexts["Outcomes: "].exists, app.debugDescription, line: line)
        assertFormAndNote(line: line)
    }

    private func assertFormAndNote(line: UInt = #line) {
        XCTAssertTrue(app.navigationBars["Form"].exists, app.debugDescription, line: line)
        XCTAssertEqual(note.value as? String, "Half-finished", line: line)
    }

    private func allowedFormGoesBackOnce() {
        app.buttons["Allow Back"].tap()
        back.press(forDuration: 1.5)
        assertShown(app.navigationBars["Tasks"])
        assertShown(app.staticTexts["Outcomes: accepted, committed Tasks"])
        Thread.sleep(forTimeInterval: 1) // A second question, move or outcome would arrive meanwhile.
        XCTAssertTrue(app.navigationBars["Tasks"].exists, app.debugDescription)
        XCTAssertTrue(app.staticTexts["Outcomes: accepted, committed Tasks"].exists, app.debugDescription)
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
    }

    private func screenAboveGoesBackOnce() {
        typeNote()
        app.buttons["Open details"].tap()
        assertShown(app.navigationBars["Details"])
        assertHoldingBackOpensNoListAbove("Details")
        back.press(forDuration: 1.5)
        assertFormIsBack(outcomes: "accepted, committed Details, accepted, committed Form")
        // The form still asks.
        back.press(forDuration: 1.5)
        assertShown(question)
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
    }

    private func twoScreensAboveGoBackOneByOne() {
        typeNote()
        app.buttons["Open details"].tap()
        assertShown(app.navigationBars["Details"])
        app.buttons["Open notes"].tap()
        assertShown(app.navigationBars["Notes"])
        assertHoldingBackOpensNoListAbove("Notes")
        back.press(forDuration: 1.5)
        assertShown(app.navigationBars["Details"])
        assertHoldingBackOpensNoListAbove("Details")
        back.press(forDuration: 1.5)
        assertFormIsBack(outcomes: "accepted, committed Details, accepted, committed Notes, "
            + "accepted, committed Details, accepted, committed Form")
    }

    private func menuAboveOpens() {
        app.buttons["Open details"].tap()
        assertShown(app.navigationBars["Details"])
        assertHoldingBackOpensNoListAbove("Details")
        app.navigationBars.buttons["More"].tap()
        assertShown(app.buttons["Mark as read"])
        capture("menu on the screen above the form")
        app.buttons["Mark as read"].tap()
        assertShown(app.staticTexts["Marked as read"])
        XCTAssertTrue(app.navigationBars["Details"].exists, app.debugDescription)
    }

    private func assertHoldingBackOpensNoListAbove(_ title: String, line: UInt = #line) {
        holdBackAndSlideOff()
        Thread.sleep(forTimeInterval: 1)
        capture("Back was held on \(title)") // Before the check, so that a failure shows the list.
        assertNoList(line: line)
        XCTAssertFalse(row("Form").exists, app.debugDescription, line: line)
        XCTAssertTrue(app.navigationBars[title].exists, app.debugDescription, line: line)
    }

    private func assertFormIsBack(outcomes: String, line: UInt = #line) {
        assertShown(app.navigationBars["Form"], line: line)
        Thread.sleep(forTimeInterval: 1) // A second move or a question would arrive meanwhile.
        XCTAssertTrue(app.staticTexts["Outcomes: \(outcomes)"].exists, app.debugDescription, line: line)
        XCTAssertTrue(app.staticTexts["Asked: 0"].exists, app.debugDescription, line: line)
        assertFormAndNote(line: line)
    }

    private func formsMenuOpens() {
        typeNote()
        capture("form before Back is touched")
        app.buttons["Start saving"].tap() // Back then refuses without a question over the menu.
        // The bridge turns the list of Back off as this touch starts, and must leave the SwiftUI menu beside it alone.
        back.tap()
        assertShown(app.staticTexts["Asked: 1"])
        app.navigationBars.buttons["More"].tap()
        assertShown(app.buttons["Clear note"])
        capture("menu of the form")
        app.buttons["Clear note"].tap()
        assertShown(app.textFields.matching(NSPredicate(format: "value != 'Half-finished'")).firstMatch)
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
        XCTAssertTrue(app.navigationBars["Form"].exists, app.debugDescription)
    }

    private func listOpensOnlyBelow() {
        typeNote()
        assertHoldingBackOpensNoList()
        // Also while leaving is allowed.
        app.buttons["Allow Back"].tap()
        assertHoldingBackOpensNoList()
        back.tap()
        assertShown(app.navigationBars["Tasks"])
        holdBackAndSlideOff()
        assertShown(row("Lists"))
        capture("list on a screen below the form, which has left")
    }

    private func assertHoldingBackOpensNoList(line: UInt = #line) {
        holdBackAndSlideOff()
        Thread.sleep(forTimeInterval: 1)
        assertNoList(line: line)
        XCTAssertTrue(app.staticTexts["Asked: 0"].exists, "Sliding off the button cancels it", line: line)
        assertFormAndNote(line: line)
    }

    private func assertNoList(line: UInt = #line) {
        for title in ["Tasks", "Lists"] { XCTAssertFalse(row(title).exists, app.debugDescription, line: line) }
    }

    private func tapGoesBackWithoutBridge() {
        app.buttons["Remove bridge"].tap()
        back.tap()
        assertShown(app.navigationBars["Tasks"])
        assertShown(app.staticTexts["Outcomes: accepted, committed Tasks"])
        XCTAssertTrue(app.staticTexts["Asked: 0"].exists, app.debugDescription)
    }

    private func listReturns(after change: String) {
        let look = (label: back.label, frame: back.frame)
        XCTAssertEqual(look.label, "Tasks")
        // The bridge must have turned the list off before it can give it back.
        back.press(forDuration: 1.5)
        assertShown(app.staticTexts["Asked: 1"])
        assertBack(looksLike: look, "after it was held")
        app.buttons[change].tap()
        assertBack(looksLike: look, "as UIKit's own button, without the bridge")
        holdBackAndSlideOff()
        assertShown(row("Lists"))
        capture("list after \(change)")
        row("Lists").tap()
        assertShown(app.navigationBars["Lists"])
        XCTAssertTrue(app.staticTexts["Asked: 1"].exists, app.debugDescription)
    }

    private func listReturnsAbove(after change: String) {
        typeNote()
        capture("form before \(change)")
        app.buttons["Open details"].tap()
        assertShown(app.navigationBars["Details"])
        assertHoldingBackOpensNoListAbove("Details")
        app.buttons[change].tap()
        holdBackAndSlideOff()
        for title in ["Form", "Tasks", "Lists"] { assertShown(row(title)) }
        XCTAssertTrue(app.navigationBars["Details"].exists, app.debugDescription)
        capture("list on Details after \(change)")
        row("Form").tap()
        assertShown(app.navigationBars["Form"])
        XCTAssertTrue(app.buttons["Open details"].isHittable, app.debugDescription)
        assertFormAndNote()
        capture("form after \(change)")
    }

    private func assertBack(looksLike look: (label: String, frame: CGRect), _ when: String, line: UInt = #line) {
        XCTAssertEqual(back.label, look.label, when, line: line)
        XCTAssertEqual(back.frame, look.frame, when, line: line)
    }

    private var back: XCUIElement { app.navigationBars.buttons.firstMatch }

    private var note: XCUIElement { app.textFields["Note"] }

    private var question: XCUIElement { app.alerts["Discard changes?"] }

    private func typeNote() {
        note.tap()
        note.typeText("Half-finished")
        XCTAssertEqual(note.value as? String, "Half-finished")
    }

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
