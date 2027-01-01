import XCTest

/// The Native buttons section of the scrolling Compose Gallery.
final class PackagingNativeButtonTests: XCTestCase {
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

    func testOneTapCallsTheCallbackOnce() {
        reveal("Save note")
        for count in 1...3 {
            app.buttons["Save note"].tap()
            assertTaps(count)
        }
        reveal("Delete note")
        app.buttons["Delete note"].tap()
        assertTaps(4)
        // A plain button shows no edge, and still takes a tap in all of its area.
        reveal("Skip note")
        app.buttons["Skip note"].tap()
        assertTaps(5)
        app.buttons["Skip note"].coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 4, dy: 4)).tap()
        assertTaps(6)
    }

    func testADragFromTheButtonScrollsWithoutATap() {
        for (taps, label) in ["Save note", "Skip note"].enumerated() {
            // With room below it for the drag.
            reveal(label, above: 0.7)
            assertADragScrolls(from: label, taps: taps)
        }
    }

    private func assertADragScrolls(from label: String, taps: Int) {
        let button = app.buttons[label]
        XCTAssertTrue(button.isHittable, app.debugDescription)
        let start = button.frame
        let from = button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        // Down, so there is always content left to scroll towards.
        from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 120)),
                   withVelocity: .default, thenHoldForDuration: 0.3)
        settle()
        XCTAssertGreaterThan(button.frame.minY, start.minY + 60, "the gallery did not scroll")
        assertTaps(taps)
        // The button still works after the drag it gave up.
        reveal(label)
        button.tap()
        assertTaps(taps + 1)
    }

    func testDisabledAndBusyButtonsCallNothing() {
        for label in ["Share note", "Send note", "Clear draft", "Erase note", "Hide note", "Drop note",
                      "Load notes", "Sync notes", "Revert draft", "Reset notes", "Find notes", "Undo draft"] {
            reveal(label)
            app.buttons[label].coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
        reveal("Save note")
        assertTaps(0)
        app.buttons["Save note"].tap()
        assertTaps(1)
    }

    func testEachButtonIsOneElementWithItsState() {
        let expected: [(label: String, enabled: Bool, value: String)] = [
            ("Add note", true, ""), ("Save note", true, ""), ("Discard draft", true, ""), ("Delete note", true, ""),
            ("Skip note", true, ""), ("Remove note", true, ""),
            ("Share note", false, ""), ("Send note", false, ""), ("Clear draft", false, ""), ("Erase note", false, ""),
            ("Hide note", false, ""), ("Drop note", false, ""),
            ("Load notes", false, "Loading"), ("Sync notes", false, "Syncing"),
            ("Revert draft", false, "Reverting"), ("Reset notes", false, "Resetting"),
            ("Find notes", false, "Searching"), ("Undo draft", false, "Undoing"),
        ]
        for button in expected {
            reveal(button.label)
            let elements = app.buttons.matching(NSPredicate(format: "label == %@", button.label))
            XCTAssertEqual(elements.count, 1, "\(button.label): \(app.debugDescription)")
            let element = app.buttons[button.label]
            XCTAssertTrue(element.exists, button.label)
            XCTAssertEqual(element.isEnabled, button.enabled, button.label)
            XCTAssertEqual(element.value as? String ?? "", button.value, button.label)
            XCTAssertGreaterThanOrEqual(element.frame.height, 44 - 0.01, button.label)
            // The last of the ready, the disabled and the busy buttons.
            if ["Remove note", "Drop note", "Undo draft"].contains(button.label) {
                let tree = XCTAttachment(string: app.debugDescription)
                tree.name = "accessibility tree at \(button.label)"
                tree.lifetime = .keepAlways
                add(tree)
                keepScreen("native buttons at \(button.label)")
            }
        }
        // The spinners belong to their buttons.
        XCTAssertEqual(app.activityIndicators.count, 0, app.debugDescription)
    }

    func testProminentTitlesAreDrawnInTheColourTheyAskFor() throws {
        for appearance in ["System", "Light"] {
            let button = app.buttons["Gallery appearance: \(appearance)"]
            XCTAssertTrue(button.existsWithin(10), app.debugDescription)
            button.tap()
            for label in ["Save note", "Delete note"] {
                reveal(label)
                XCTAssertGreaterThan(try whitePixels(in: app.buttons[label].screenshot().image), 100,
                                     "\(label) after \(appearance)")
            }
            keepScreen("prominent titles after \(appearance)")
            while !button.exists || !button.isHittable {
                guard app.staticTexts["Component gallery"].frame.minY < 0 else { break }
                app.swipeDown(velocity: .fast)
            }
        }
    }

    private func whitePixels(in image: UIImage) throws -> Int {
        let source = try XCTUnwrap(image.cgImage)
        var bytes = [UInt8](repeating: 0, count: source.width * source.height * 4)
        let context = try XCTUnwrap(CGContext(
            data: &bytes, width: source.width, height: source.height, bitsPerComponent: 8, bytesPerRow: source.width * 4,
            space: try XCTUnwrap(CGColorSpace(name: CGColorSpace.sRGB)), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ))
        context.draw(source, in: CGRect(x: 0, y: 0, width: source.width, height: source.height))
        // Inside the button, clear of the page behind its round ends.
        let columns = source.height / 2..<source.width - source.height / 2
        let rows = source.height / 4..<source.height * 3 / 4
        return rows.reduce(0) { count, row in
            count + columns.count { column in
                let pixel = (row * source.width + column) * 4
                return bytes[pixel..<pixel + 3].allSatisfy { $0 > 245 }
            }
        }
    }

    func testLongLabelsWrapInsideTheirWidthsAtTheLargestTextSize() {
        app.terminate()
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        for (label, width) in [("Save changes", 160.0), ("Download the training schedule", 300.0),
                               ("See every training session of this season", 300.0)] {
            reveal(label)
            assertWraps(label, width: width)
            keepScreen("\(label) at the largest text size")
        }
    }

    private func assertWraps(_ label: String, width: CGFloat) {
        let button = app.buttons[label]
        XCTAssertEqual(button.frame.width, width, accuracy: 0.5)
        let text = button.staticTexts[label].frame
        XCTAssertGreaterThan(text.height, 120, "the largest text size did not reach the button")
        XCTAssertTrue(button.frame.contains(text), "\(text) in \(button.frame)")
        XCTAssertTrue(app.frame.contains(button.frame), "the capture does not show all of \(button.frame)")
    }

    private func keepScreen(_ name: String) {
        let screen = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screen.name = name
        screen.lifetime = .keepAlways
        add(screen)
    }

    private static let aboveTheTabBar: CGFloat = 0.89

    /// Scrolls until the button is clear of the tab bar and low enough for the count of taps above it to show.
    private func reveal(_ label: String, above share: CGFloat = PackagingNativeButtonTests.aboveTheTabBar) {
        XCTAssertTrue(app.staticTexts["Component gallery"].existsWithin(10), app.debugDescription)
        let screen = app.frame
        func shows(_ label: String) -> Bool {
            let button = app.buttons[label]
            // Asking whether a button outside the screen is hittable can fail the test instead of answering no.
            return button.exists && button.frame.minY > 250 && button.frame.maxY < screen.height * share && button.isHittable
        }
        if shows(label) { return }
        // A swipe can carry the button past. So this goes on until the last button of the page is clear of the tab bar,
        // where every other one is above it, and short drags go back from there.
        let last = app.buttons["See every training session of this season"]
        for _ in 0..<100 where !shows(label) && !(last.exists && last.frame.maxY < screen.height * Self.aboveTheTabBar) {
            app.swipeUp(velocity: .slow)
        }
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.97, dy: 0.4))
        for _ in 0..<40 where !shows(label) {
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 130)),
                       withVelocity: .default, thenHoldForDuration: 0.1)
        }
        // A tap while the page still moves would only stop it.
        settle()
        XCTAssertTrue(shows(label), app.debugDescription)
    }

    private func assertTaps(_ count: Int) {
        let expected = app.staticTexts["Button taps: \(count)"]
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
}
