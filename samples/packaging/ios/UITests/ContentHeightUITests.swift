import XCTest

/// A sheet that is as high as its content, as a person uses it.
final class ContentHeightUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private let components = ["sheet", "steps"]

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        if XCUIDevice.shared.orientation != .portrait { XCUIDevice.shared.orientation = .portrait }
    }

    override func tearDown() {
        XCUIDevice.shared.orientation = .portrait
        super.tearDown()
    }

    func testRows() {
        for component in components {
            open(component, "rows")
            assertFits("\(component)-rows")
            tap("Add")
            tap("Add")
            assertFits("\(component)-rows-more")
            if component == "steps" {
                tap("Next")
                XCTAssertTrue(app.navigationBars["Second"].waitForExistence(timeout: 5))
                assertFits("steps-second")
                app.navigationBars.buttons.firstMatch.tap()
                XCTAssertTrue(app.navigationBars["First"].waitForExistence(timeout: 5))
                assertFits("steps-first-again")
            }
        }
    }

    func testContentWithoutAnEndIsAsHighAsALargeSheet() {
        for component in components {
            open(component, "fill", "--large")
            let large = settledHeights().sheet
            capture("\(component)-large")
            for content in ["fill", "column", "list"] {
                open(component, content)
                XCTAssertEqual(settledHeights().sheet, large, accuracy: 1, "\(component) \(content)")
                capture("\(component)-\(content)")
                if content != "fill" { scrollToTheEnd("\(component)-\(content)-end") }
            }
        }
    }

    private func scrollToTheEnd(_ name: String) {
        // The row with its space and its line, not only its text.
        let whole = row(2).frame.height
        let last = row(40)
        // A Column tells the whole frame of a row that it does not show, and a list cuts it at its edge.
        let end = settledHeights().end
        let isShown = { last.exists && self.app.staticTexts["Player 40"].isHittable && last.frame.height >= whole - 0.5 && last.frame.maxY <= end }
        // On an iPad the sheet is in the middle of the screen.
        let window = app.windows.firstMatch
        for _ in 0..<20 where !isShown() {
            window.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.65))
                .press(forDuration: 0.05, thenDragTo: window.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)))
        }
        XCTAssertGreaterThan(whole, app.staticTexts["Player 40"].frame.height + 20, name)
        XCTAssertTrue(isShown(), "\(name): the last row is not whole above the safe area at \(end): \(last.frame)")
        capture(name)
    }

    private func row(_ number: Int) -> XCUIElement { app.descendants(matching: .any)["Row \(number)"].firstMatch }

    /// Before the finger lets go, the person can still stay, so the height waits for that and not for the end of the move.
    func testTheHeightFollowsASwipeBackAndStaysWhenTheSwipeIsCancelled() {
        open("steps", "rows")
        let first = settledHeights().sheet
        tap("Next")
        XCTAssertTrue(app.navigationBars["Second"].waitForExistence(timeout: 5))
        let second = settledHeights().sheet
        XCTAssertGreaterThan(second, first + 100)
        swipeBack(to: 0.25)
        XCTAssertTrue(app.navigationBars["Second"].exists)
        XCTAssertEqual(settledHeights().sheet, second, accuracy: 1, "cancelled")
        assertFits("steps-swipe-cancelled")
        swipeBack(to: 0.9)
        XCTAssertTrue(app.navigationBars["First"].waitForExistence(timeout: 5))
        XCTAssertEqual(settledHeights().sheet, first, accuracy: 1, "completed")
        assertFits("steps-swipe-completed")
    }

    /// Holds still at the end, so that only the place decides and not the speed.
    private func swipeBack(to end: CGFloat) {
        let bar = app.navigationBars.firstMatch
        let start = bar.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 2, dy: 150))
        let place = bar.coordinate(withNormalizedOffset: CGVector(dx: end, dy: 0)).withOffset(CGVector(dx: 0, dy: 150))
        start.press(forDuration: 0.05, thenDragTo: place, withVelocity: 300, thenHoldForDuration: 0.5)
    }

    func testAFieldStaysAboveTheKeyboardWhileContentIsAdded() {
        for component in components {
            open(component, "fill", "--large")
            let highest = settledHeights().top
            open(component, "field")
            let (before, _, _, top, _) = settledHeights()
            assertFits("\(component)-field")
            let field = app.textViews["Note"].firstMatch
            // What is above the lower edge of the field once there is a row more.
            let needed = settledFrame(of: field).maxY - top + row(2).frame.height
            openKeyboard(field)
            assertAbove(field, "\(component)-keyboard")
            tap("Add")
            XCTAssertTrue(app.staticTexts["Player 4"].waitForExistence(timeout: 5))
            // On an unfolded iPhone Duo not all of it may fit. Then the next key brings the field back.
            let hasRoom = needed <= settledFrame(of: keyboard).minY - highest
            print("ROOM \(component): needs \(needed), has \(settledFrame(of: keyboard).minY - highest)")
            let window = app.windows.firstMatch.frame.size
            let isOpenDuo = UIDevice.current.userInterfaceIdiom == .phone && min(window.width, window.height) > 500
            XCTAssertTrue(hasRoom || isOpenDuo, "\(component): \(needed)")
            if hasRoom { assertAbove(field, "\(component)-keyboard-row") }
            field.typeText("K")
            assertAbove(field, hasRoom ? "\(component)-keyboard-key" : "\(component)-keyboard-row")
            field.typeText("ept\n")
            XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 10))
            assertFits("\(component)-keyboard-closed")
            XCTAssertGreaterThan(settledHeights().sheet, before + 20, "One row more")
            XCTAssertEqual(field.value as? String, "Kept")
        }
    }

    private func openKeyboard(_ field: XCUIElement) {
        field.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10))
        // A new simulator explains swipe typing over the keyboard, once.
        let explained = app.buttons["Continue"]
        if explained.waitForExistence(timeout: 1) { explained.tap() }
    }

    /// Before iOS 26 the row of suggestions is an element of its own above the keys.
    private var keyboard: XCUIElement {
        let whole = app.otherElements["inputView"].firstMatch
        let suggestions = app.otherElements["SystemInputAssistantView"].firstMatch
        return whole.exists ? whole : suggestions.exists ? suggestions : app.keyboards.firstMatch
    }

    private func assertAbove(_ field: XCUIElement, _ name: String) {
        let keyboard = settledFrame(of: keyboard)
        let place = settledFrame(of: field)
        capture(name)
        XCTAssertLessThanOrEqual(place.maxY, keyboard.minY, "\(name): the keyboard covers the field")
        XCTAssertGreaterThan(place.height, 40, name)
    }

    func testTurningTheDeviceKeepsTheContentsHeightAndTheText() {
        for component in components {
            // The most that UIKit gives a sheet in the turned window, from one without this library.
            XCUIDevice.shared.orientation = .landscapeLeft
            open("uikit", "fill")
            waitUntil { self.app.frame.width > self.app.frame.height }
            let highest = settledHeights().sheet
            open(component, "fill")
            XCTAssertEqual(settledHeights().sheet, highest, accuracy: 1, component)
            XCUIDevice.shared.orientation = .portrait
            open(component, "field")
            let field = app.textViews["Note"].firstMatch
            openKeyboard(field)
            field.typeText("Kept\n")
            XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 10))
            let upright = settledHeights().sheet
            XCUIDevice.shared.orientation = .landscapeLeft
            waitUntil { self.app.frame.width > self.app.frame.height }
            assertFits("\(component)-turned", highest: highest)
            XCTAssertEqual(field.value as? String, "Kept")
            XCUIDevice.shared.orientation = .portrait
            waitUntil { self.app.frame.height > self.app.frame.width }
            assertFits("\(component)-turned-back")
            XCTAssertEqual(settledHeights().sheet, upright, accuracy: 1)
            XCTAssertEqual(field.value as? String, "Kept")
        }
    }

    func testAGuardedOrHeldSheetStaysAndAFreeOneCloses() {
        for (component, refusals) in [("sheet", [("Guard", "Stop guarding"), ("Hold", "Let go")]), ("steps", [("Guard", "Stop guarding")])] {
            open(component, "rows", "--close")
            for (refuse, allow) in refusals {
                tap(refuse)
                XCTAssertTrue(app.buttons[allow].waitForExistence(timeout: 5))
                dragDown()
                let before = settledHeights().sheet
                tap("Add")
                assertFits("\(component)-\(refuse)-more")
                XCTAssertGreaterThan(settledHeights().sheet, before + 20, "\(component) \(refuse) follows its content")
                dragDown()
                XCTAssertFalse(app.buttons["Close"].isEnabled, "\(component) \(refuse)")
                assertFits("\(component)-\(refuse)")
                tap(allow)
                XCTAssertTrue(app.buttons[refuse].waitForExistence(timeout: 5))
            }
            app.buttons["Close"].tap()
            XCTAssertTrue(app.staticTexts["Closed 1"].waitForExistence(timeout: 5), component)
            tap("Open")
            _ = settledHeights()
            dragDown()
            XCTAssertTrue(app.staticTexts["Closed 2"].waitForExistence(timeout: 5), component)
        }
    }

    private func waitUntil(_ condition: @escaping () -> Bool) {
        wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in condition() }, object: nil)], timeout: 10)
    }

    private func dragDown() {
        let bar = app.navigationBars.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        bar.press(forDuration: 0.05, thenDragTo: bar.withOffset(CGVector(dx: 0, dy: 500)))
    }

    private func open(_ component: String, _ content: String, _ arguments: String...) {
        app.launchArguments = ["--content-height", component, content] + arguments
        app.launch()
        tap("Open")
        XCTAssertTrue(app.staticTexts["Players"].waitForExistence(timeout: 20), app.debugDescription)
    }

    private func tap(_ label: String) {
        let button = app.buttons[label].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 10), label)
        button.tap()
    }

    /// The sheet is as high as its parts, or as high as it can be.
    private func assertFits(_ name: String, highest: CGFloat = .infinity, line: UInt = #line) {
        let heights = settledHeights()
        capture("\(name)")
        print("HEIGHTS \(name): \(heights), highest \(highest)")
        XCTAssertEqual(heights.sheet, min(heights.parts, highest), accuracy: 1, name, line: line)
        // Nothing of it is in the safe area, and no space is left above that.
        if heights.parts <= highest { XCTAssertEqual(heights.space, 0, accuracy: 1, name, line: line) }
    }

    /// The heights once five reads in a row agree. The page measures them every 0.1 seconds.
    private func settledHeights() -> (sheet: CGFloat, parts: CGFloat, end: CGFloat, top: CGFloat, space: CGFloat) {
        let heading = app.staticTexts["Players"]
        var last = "", same = 0
        let settled = NSPredicate { _, _ in
            guard heading.exists, let value = heading.value as? String, !value.isEmpty else { return false }
            same = value == last ? same + 1 : 0
            last = value
            Thread.sleep(forTimeInterval: 0.15)
            return same >= 4
        }
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: settled, object: nil)], timeout: 20), .completed, app.debugDescription)
        let parts = last.split(separator: " ").compactMap { Double($0) }
        XCTAssertEqual(parts.count, 5, last)
        return (parts[0], parts[1], parts[2], parts[3], parts[4])
    }

    private func settledFrame(of element: XCUIElement) -> CGRect {
        var frame = CGRect.null, same = 0
        let settled = NSPredicate { _, _ in
            guard element.exists else { return false }
            let next = element.frame
            same = next == frame ? same + 1 : 0
            frame = next
            return same == 2
        }
        XCTAssertEqual(XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: settled, object: nil)], timeout: 20), .completed, app.debugDescription)
        return frame
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
