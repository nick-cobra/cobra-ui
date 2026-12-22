import XCTest

/// Two native buttons embedded in a scrolling Compose list.
final class PackagingGlassTrialTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
        app.launch()
    }

    func testThePageOpensFromGalleryAndClosesBackToIt() throws {
        try openTrial()
        app.buttons["Close trial"].tap()
        XCTAssertTrue(button("Fixed").disappearsWithin(5), app.debugDescription)
        XCTAssertTrue(entry.isHittable, app.debugDescription)
        try openTrial()
    }

    func testEarlierVersionsHaveNoEntry() throws {
        if #available(iOS 26.0, *) { throw XCTSkip("iOS 26 and later show the entry") }
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        // An entry below the screen would be missing from the tree, so look on the way and at the end of the page.
        var before = [String]()
        var now = visibleTexts()
        while now != before {
            XCTAssertFalse(entry.exists, app.debugDescription)
            before = now
            app.swipeUp()
            settle()
            now = visibleTexts()
        }
        XCTAssertFalse(now.contains { $0.contains("Component gallery") }, "the gallery did not scroll")
        XCTAssertFalse(entry.exists, app.debugDescription)
    }

    func testOneTapAddsOneOnEachButton() throws {
        try openTrial()
        for count in 1...3 {
            button("Fixed").tap()
            assertCount(count, of: "Fixed")
            assertCount(count - 1, of: "In a row")
            button("In a row").tap()
            assertCount(count, of: "In a row")
            assertCount(count, of: "Fixed")
        }
    }

    func testADragFromTheButtonInTheRowScrollsWithoutATap() throws {
        try openTrial()
        let inRow = button("In a row")
        let start = inRow.frame
        let fixed = button("Fixed").frame
        let from = inRow.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -160)),
                   withVelocity: .default, thenHoldForDuration: 0.3)
        settle()
        XCTAssertLessThan(inRow.frame.minY, start.minY - 80, "the list did not scroll")
        XCTAssertEqual(button("Fixed").frame, fixed)
        assertCount(0, of: "In a row")
        assertCount(0, of: "Fixed")
        // The control still works after the drag it gave up.
        inRow.tap()
        assertCount(1, of: "In a row")
    }

    func testEachControlIsOneButtonWithItsLabel() throws {
        try openTrial()
        let tree = XCTAttachment(string: app.debugDescription)
        tree.name = "accessibility tree"
        tree.lifetime = .keepAlways
        add(tree)
        // Every button on the page, so one without a label, or a second one for the same control, fails too.
        XCTAssertEqual(app.buttons.allElementsBoundByIndex.map(\.label).sorted(),
                       ["Close trial", "Fixed: 0 taps", "In a row: 0 taps"], app.debugDescription)
        for control in app.buttons.allElementsBoundByIndex {
            XCTAssertTrue(control.isEnabled, control.label)
        }
    }

    /// An overlaid button draws above Compose and takes its touches, so the page keeps the three apart sideways.
    func testTheButtonInTheRowPassesTheOtherControlsWithoutCoveringThem() throws {
        try openTrial()
        let close = app.buttons["Close trial"]
        let inRow = button("In a row")
        XCTAssertGreaterThanOrEqual(inRow.frame.minX, close.frame.maxX)
        XCTAssertGreaterThanOrEqual(inRow.frame.minX, button("Fixed").frame.maxX)
        // Scroll until the button in the row is level with Close.
        for _ in 0..<8 where abs(inRow.frame.midY - close.frame.midY) > 12 {
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.7))
            let distance = min(200, inRow.frame.midY - close.frame.midY)
            // A drag scrolls by a little less than its length, so the last one overshoots nothing.
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -distance - 10)),
                       withVelocity: 100, thenHoldForDuration: 0.5)
            settle()
        }
        XCTAssertLessThan(abs(inRow.frame.midY - close.frame.midY), 30, "the two are not level")
        inRow.tap()
        assertCount(1, of: "In a row")
        button("Fixed").tap()
        assertCount(1, of: "Fixed")
        assertCount(1, of: "In a row")
        close.tap()
        XCTAssertTrue(inRow.disappearsWithin(5), app.debugDescription)
    }

    private var entry: XCUIElement { app.buttons["Show glass button trial"] }

    private func button(_ name: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "\(name): ")).firstMatch
    }

    /// Asking whether an element outside the screen is hittable can fail the test instead of answering no.
    private func isReachable(_ element: XCUIElement) -> Bool {
        element.exists && app.frame.contains(element.frame) && element.isHittable
    }

    private func visibleTexts() -> [String] {
        app.staticTexts.allElementsBoundByIndex.filter { app.frame.contains($0.frame) }.map { "\($0.label) \($0.frame)" }
    }

    private func openTrial() throws {
        guard #available(iOS 26.0, *) else { throw XCTSkip("The entry needs iOS 26 or later") }
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        for _ in 0..<8 where !isReachable(entry) { app.swipeUp() }
        XCTAssertTrue(entry.exists, app.debugDescription)
        // A tap while the list still bounces would only stop it.
        settle()
        entry.tap()
        XCTAssertTrue(button("Fixed").existsWithin(5), app.debugDescription)
        XCTAssertTrue(button("In a row").existsWithin(5), app.debugDescription)
        settle()
    }

    private func assertCount(_ count: Int, of name: String) {
        let expected = app.buttons["\(name): \(count) taps"]
        XCTAssertTrue(expected.existsWithin(5), app.debugDescription)
        settle()
        XCTAssertTrue(expected.exists, "a second event arrived: \(app.debugDescription)")
    }

    private func settle() {
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: 1)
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
