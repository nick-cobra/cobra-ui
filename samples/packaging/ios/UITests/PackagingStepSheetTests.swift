import UIKit
import XCTest

/// The synthetic "Lists → Items" flow in a real step sheet.
final class PackagingStepSheetTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        print("VoiceOver is \(UIAccessibility.isVoiceOverRunning ? "on" : "off")")
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
        app.launch()
    }

    func testPushSystemBackEdgeSwipeAndRootClose() {
        openFlow()
        XCTAssertTrue(bar("Lists").buttons["Close flow"].exists, app.debugDescription)
        XCTAssertTrue(app.buttons["Sheet Grabber"].firstMatch.exists, app.debugDescription)
        capture("1 root with leading close")

        openItems()
        // UIKit keeps the root's Close in the tree while it morphs into Back; it must then be gone.
        XCTAssertTrue(app.buttons["Close flow"].disappearsWithin(5), "a pushed step has the system Back only")
        capture("2 pushed step with system Back")
        systemBack()
        XCTAssertTrue(app.buttons["Open weekend list"].existsWithin(5), app.debugDescription)

        openItems()
        edgeSwipe()
        XCTAssertTrue(bar("Lists").existsWithin(5), app.debugDescription)
        XCTAssertTrue(app.buttons["Open weekend list"].existsWithin(5), app.debugDescription)
        // The caller removed the step that was swiped away, so the same push works again.
        openItems()
        systemBack()

        bar("Lists").buttons["Close flow"].tap()
        assertFlowClosed(1)
    }

    func testAGuardRefusesBackEdgeSwipeAndSwipeDown() {
        openFlow()
        openItems()
        app.switches["Guard step flow"].tap()

        systemBack()
        XCTAssertTrue(bar("Items").exists, app.debugDescription)
        edgeSwipe()
        XCTAssertTrue(bar("Items").exists, app.debugDescription)
        dragSystemGrabber()
        XCTAssertTrue(bar("Items").exists, app.debugDescription)
        XCTAssertFalse(app.alerts.firstMatch.exists, "a guard refuses silently")

        app.switches["Guard step flow"].tap()
        systemBack()
        XCTAssertTrue(bar("Lists").existsWithin(5), app.debugDescription)
        XCTAssertTrue(bar("Lists").buttons["Close flow"].isEnabled)
    }

    func testHoldingBackDoesNotLeaveAGuardedStep() {
        openFlow()
        openItems()
        app.switches["Guard step flow"].tap()
        holdSystemBack()
        XCTAssertTrue(bar("Items").exists, app.debugDescription)
        assertHoldingBackOpensNoList()
        XCTAssertTrue(bar("Items").exists, app.debugDescription)

        app.switches["Guard step flow"].tap()
        holdSystemBack()
        XCTAssertTrue(app.buttons["Open weekend list"].existsWithin(5), app.debugDescription)
    }

    func testHoldingBackCannotSkipAStep() {
        // Sliding off Back would drag a sheet down, so this uses the full-screen style.
        let style = app.buttons["Step flow style: Sheet"]
        reveal(style)
        style.tap()
        openFlow()
        openItems()
        app.switches["Guard step flow"].tap()
        app.buttons["Pick item date"].tap()
        XCTAssertTrue(bar("Item date").existsWithin(5), app.debugDescription)
        assertHoldingBackOpensNoList()
        XCTAssertTrue(bar("Item date").exists, app.debugDescription)
        holdSystemBack()
        XCTAssertTrue(bar("Item date").exists, app.debugDescription)

        // Without the guard, holding Back opens no list either and goes back exactly one step.
        app.buttons["Done"].tap()
        XCTAssertTrue(app.switches["Guard step flow"].existsWithin(5), app.debugDescription)
        app.switches["Guard step flow"].tap()
        app.buttons["Pick item date"].tap()
        XCTAssertTrue(bar("Item date").existsWithin(5), app.debugDescription)
        assertHoldingBackOpensNoList()
        XCTAssertTrue(bar("Item date").exists, app.debugDescription)
        holdSystemBack()
        XCTAssertTrue(app.buttons["Pick item date"].existsWithin(5), app.debugDescription)
        XCTAssertFalse(bar("Lists").exists, app.debugDescription)
    }

    func testADirtyDraftSurvivesEveryDeclinedExitAndCompletesOnceOnDiscard() {
        openFlow()
        openItems()
        typeItem("Cones")

        dragSystemGrabber()
        let alert = app.alerts["Discard draft?"]
        XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
        capture("3 confirmation after a dirty swipe-down")
        alert.buttons["Keep editing"].tap()
        XCTAssertTrue(alert.disappearsWithin(5), app.debugDescription)
        XCTAssertEqual(app.textViews["New item"].value as? String, "Cones")
        // Every attempt asks again.
        dragSystemGrabber()
        XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
        alert.buttons["Keep editing"].tap()
        XCTAssertTrue(alert.disappearsWithin(5), app.debugDescription)

        systemBack()
        let close = bar("Lists").buttons["Close flow"]
        XCTAssertTrue(close.existsWithin(5), app.debugDescription)
        for _ in 0..<2 {
            close.tap()
            XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
            alert.buttons["Keep editing"].tap()
            XCTAssertTrue(alert.disappearsWithin(5), app.debugDescription)
            XCTAssertTrue(close.isEnabled, "a declined Close is available again")
        }
        openItems()
        XCTAssertEqual(app.textViews["New item"].value as? String, "Cones")
        systemBack()
        close.tap()
        XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
        alert.buttons["Discard"].tap()
        assertFlowClosed(1)
    }

    func testPickerStepsKeepTheOldValueOnBackAndCommitOnDone() {
        openFlow()
        openItems()

        app.buttons["Pick item date"].tap()
        XCTAssertTrue(bar("Item date").existsWithin(5), app.debugDescription)
        chooseDay(21)
        systemBack()
        XCTAssertTrue(app.staticTexts["Item date: 2026-07-14"].existsWithin(5), app.debugDescription)

        app.buttons["Pick item date"].tap()
        XCTAssertTrue(bar("Item date").existsWithin(5), app.debugDescription)
        chooseDay(22)
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Item date: 2026-07-22"].existsWithin(5), app.debugDescription)

        app.buttons["Pick item time"].tap()
        XCTAssertTrue(bar("Item time").existsWithin(5), app.debugDescription)
        chooseHour(twelveHour: 7, twentyFourHour: 19)
        systemBack()
        XCTAssertTrue(app.staticTexts["Item time: 18:00"].existsWithin(5), app.debugDescription)

        app.buttons["Pick item time"].tap()
        XCTAssertTrue(bar("Item time").existsWithin(5), app.debugDescription)
        chooseHour(twelveHour: 8, twentyFourHour: 20)
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["Item time: 20:00"].existsWithin(5), app.debugDescription)
    }

    func testFullScreenHasTheSameStackAndNoInteractiveDismissal() {
        let style = app.buttons["Step flow style: Sheet"]
        reveal(style)
        style.tap()
        openFlow()
        XCTAssertFalse(app.buttons["Sheet Grabber"].exists, app.debugDescription)
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12))
            .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.95)))
        XCTAssertTrue(bar("Lists").exists, app.debugDescription)

        // The caller's composition is off screen here, and must still drive the stack and its alert.
        openItems()
        typeItem("Bibs")
        systemBack()
        XCTAssertTrue(bar("Lists").existsWithin(5), app.debugDescription)
        let close = bar("Lists").buttons["Close flow"]
        close.tap()
        let alert = app.alerts["Discard draft?"]
        XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
        alert.buttons["Keep editing"].tap()
        XCTAssertTrue(alert.disappearsWithin(5), app.debugDescription)
        XCTAssertTrue(close.isEnabled)
        close.tap()
        XCTAssertTrue(alert.existsWithin(5), app.debugDescription)
        alert.buttons["Discard"].tap()
        assertFlowClosed(1)
    }

    private func bar(_ title: String) -> XCUIElement { app.navigationBars[title] }

    private func reveal(_ element: XCUIElement) {
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        for _ in 0..<8 where !element.isHittable { app.scrollViews.firstMatch.swipeUp() }
        XCTAssertTrue(element.existsWithin(5) && element.isHittable, app.debugDescription)
    }

    private func openFlow() {
        let show = app.buttons["Show step flow"]
        reveal(show)
        show.tap()
        XCTAssertTrue(bar("Lists").existsWithin(5), app.debugDescription)
        XCTAssertTrue(app.buttons["Open weekend list"].existsWithin(5), app.debugDescription)
    }

    private func openItems() {
        app.buttons["Open weekend list"].tap()
        XCTAssertTrue(bar("Items").existsWithin(5), app.debugDescription)
        XCTAssertTrue(app.switches["Guard step flow"].existsWithin(5), app.debugDescription)
    }

    private func systemBack() { systemBackButton().tap() }

    private func holdSystemBack() {
        systemBackButton().press(forDuration: 1.5)
        capture("Back held and released")
    }

    /// Lifting elsewhere would leave UIKit's list of earlier steps open.
    private func assertHoldingBackOpensNoList() {
        systemBackButton().coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .press(forDuration: 1.5, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.9)))
        capture("Back held and slid off")
        for title in ["Items", "Lists"] {
            XCTAssertFalse(app.collectionViews.buttons[title].exists, app.debugDescription)
        }
    }

    private func systemBackButton() -> XCUIElement {
        // The root's Close may still be morphing into Back straight after a push; it must then be gone.
        XCTAssertTrue(app.buttons["Close flow"].disappearsWithin(5), "a pushed step has the system Back only")
        let bar = app.navigationBars.allElementsBoundByIndex.last!
        let back: XCUIElement
        if #available(iOS 26, *) {
            back = bar.buttons["BackButton"]
        } else {
            back = bar.buttons.firstMatch // It has no identifier there.
        }
        XCTAssertTrue(back.existsWithin(5), app.debugDescription)
        return back
    }

    private func edgeSwipe() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.6))
            .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.6)))
    }

    private func dragSystemGrabber() {
        let grabber = app.buttons["Sheet Grabber"].firstMatch
        XCTAssertTrue(grabber.exists, app.debugDescription)
        grabber.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
            .press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)))
    }

    private func typeItem(_ text: String) {
        let field = app.textViews["New item"]
        XCTAssertTrue(field.existsWithin(5), app.debugDescription)
        field.tap()
        field.typeText("\(text)\n")
        XCTAssertTrue(app.keyboards.firstMatch.disappearsWithin(5), app.debugDescription)
        XCTAssertEqual(field.value as? String, text)
    }

    private func chooseDay(_ day: Int) {
        let date = app.buttons.matching(NSPredicate(format: "label MATCHES %@", ".*\\b\(day)\\b.*")).firstMatch
        XCTAssertTrue(date.existsWithin(5), app.debugDescription)
        date.tap()
    }

    private func chooseHour(twelveHour: Int, twentyFourHour: Int) {
        let hour = app.pickerWheels.element(boundBy: 0)
        XCTAssertTrue(hour.existsWithin(5), app.debugDescription)
        let count = app.pickerWheels.count
        XCTAssertTrue((2...3).contains(count), app.debugDescription)
        hour.adjust(toPickerWheelValue: String(count == 3 ? twelveHour : twentyFourHour))
    }

    private func assertFlowClosed(_ count: Int) {
        XCTAssertTrue(app.staticTexts["Step flow closed: \(count)"].existsWithin(5), app.debugDescription)
        XCTAssertFalse(app.navigationBars["Lists"].exists, app.debugDescription)
    }

    private func capture(_ name: String) {
        // Let a push or an alert finish animating before the frame is taken.
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: 1)
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}

private extension XCUIElement {
    func existsWithin(_ timeout: TimeInterval) -> Bool {
        exists || waitForExistence(timeout: timeout)
    }

    func disappearsWithin(_ timeout: TimeInterval) -> Bool {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: self)
        return XCTWaiter.wait(for: [gone], timeout: timeout) == .completed
    }
}
