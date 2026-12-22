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
        for name in ["GLASS_TRIAL_CONFIGURATION", "GLASS_TRIAL_STYLE"] {
            app.launchEnvironment[name] = ProcessInfo.processInfo.environment[name]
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
        let last = app.staticTexts["Step flow closed: 0"]
        for _ in 0..<8 where !(last.exists && last.isHittable) { app.swipeUp() }
        XCTAssertTrue(last.isHittable, app.debugDescription)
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
        for name in ["Fixed", "In a row"] {
            let controls = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", name))
            XCTAssertEqual(controls.count, 1, app.debugDescription)
            XCTAssertEqual(controls.firstMatch.label, "\(name): 0 taps")
            XCTAssertTrue(controls.firstMatch.isEnabled)
        }
    }

    private var entry: XCUIElement { app.buttons["Show glass button trial"] }

    private func button(_ name: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "\(name): ")).firstMatch
    }

    private func openTrial() throws {
        guard #available(iOS 26.0, *) else { throw XCTSkip("The entry needs iOS 26 or later") }
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        for _ in 0..<8 where !(entry.exists && entry.isHittable) { app.swipeUp() }
        XCTAssertTrue(entry.exists, app.debugDescription)
        // A tap while the list still bounces would only stop it.
        settle()
        entry.tap()
        XCTAssertTrue(button("Fixed").existsWithin(5), app.debugDescription)
        XCTAssertTrue(button("In a row").existsWithin(5), app.debugDescription)
        settle()
        let environment = ProcessInfo.processInfo.environment
        if let wanted = environment["GLASS_TRIAL_CONFIGURATION"], let style = environment["GLASS_TRIAL_STYLE"] {
            XCTAssertTrue(app.staticTexts["\(wanted) \(style)"].exists, "wrong configuration: \(app.debugDescription)")
        }
    }

    func testObservationFlingForRecording() throws {
        try openTrial()
        for direction in [-1.0, 1.0] {
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: direction < 0 ? 0.6 : 0.4))
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: direction * 150)),
                       withVelocity: XCUIGestureVelocity(rawValue: 800), thenHoldForDuration: 0)
            settle(); settle()
            print("OBSERVED fling direction \(direction): row button \(button("In a row").frame)")
        }
    }

    func testObservationDragAfterHolding() throws {
        for hold in [0.05, 0.1, 0.3, 0.6] {
            app.terminate()
            app.launch()
            try openTrial()
            let inRow = button("In a row")
            let before = inRow.frame.minY
            let from = inRow.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            from.press(forDuration: hold, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -160)),
                       withVelocity: .default, thenHoldForDuration: 0.3)
            settle()
            print("OBSERVED hold \(hold) s: moved \(inRow.frame.minY - before) pt, label \(inRow.label)")
        }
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
