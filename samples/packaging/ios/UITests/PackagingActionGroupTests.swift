import XCTest

/// The Action group section of the scrolling Compose Gallery.
final class PackagingActionGroupTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private var labels = ["Report", "Complete job"]
    private var first: XCUIElement { app.buttons[labels[0]] }
    private var second: XCUIElement { app.buttons[labels[1]] }

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
    }

    func testTheActionsAreSideBySideAtTheDefaultTextSize() {
        launch(textSize: "UICTContentSizeCategoryL")
        XCTAssertEqual(first.frame.minY, second.frame.minY, accuracy: 0.5)
        XCTAssertEqual(first.frame.width, second.frame.width, accuracy: 0.5)
        XCTAssertEqual(first.frame.height, second.frame.height, accuracy: 0.5)
        XCTAssertEqual(second.frame.minX - first.frame.maxX, 24, accuracy: 0.5)
        checkActions("side by side")
    }

    func testTheMainActionFillsTheRowAtTheDefaultTextSize() {
        labels = ["Go back", "Continue to payment"]
        launch(textSize: "UICTContentSizeCategoryL")
        XCTAssertEqual(first.frame.minY, second.frame.minY, accuracy: 0.5)
        XCTAssertEqual(first.frame.height, second.frame.height, accuracy: 0.5)
        XCTAssertEqual(second.frame.minX - first.frame.maxX, 12, accuracy: 0.5)
        XCTAssertLessThan(first.frame.width, second.frame.width / 2)
        XCTAssertLessThan(second.staticTexts[second.label].frame.height, 30, "more than one line")
        checkActions("main action fills")
    }

    func testTheMainActionIsStackedAndReadableAtTheLargestTextSize() {
        labels = ["Go back", "Continue to payment"]
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL")
        checkStacked(space: 12)
        XCTAssertGreaterThan(second.staticTexts[second.label].frame.height, 50, "the text size did not reach the button")
        checkActions("main action, stacked")
    }

    func testTheActionsAreStackedAndReadableAtTheLargestTextSize() {
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL")
        checkStacked()
        XCTAssertGreaterThan(second.staticTexts[second.label].frame.height, 50, "the text size did not reach the button")
        checkActions("stacked")
    }

    func testTheActionsAreStackedInANarrowWindow() {
        launch(textSize: "UICTContentSizeCategoryL", narrow: true)
        checkStacked()
        checkActions("narrow, stacked")
    }

    func testTheActionsAreStackedAndReadableAtTheLargestTextSizeInANarrowWindow() {
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL", narrow: true)
        checkStacked()
        XCTAssertGreaterThan(second.staticTexts[second.label].frame.height, 50, "the text size did not reach the button")
        checkActions("narrow, stacked at the largest text size")
    }

    private func checkStacked(space: CGFloat = 24) {
        XCTAssertEqual(second.frame.minY - first.frame.maxY, space, accuracy: 0.5)
        XCTAssertEqual(first.frame.minX, second.frame.minX, accuracy: 0.5)
        XCTAssertEqual(first.frame.width, second.frame.width, accuracy: 0.5)
    }

    /// Both labels are inside their buttons, the declared order is the accessibility order, and each tap reaches its action.
    private func checkActions(_ name: String) {
        for button in [first, second] {
            let text = button.staticTexts[button.label].frame
            XCTAssertTrue(button.frame.contains(text), "\(text) in \(button.frame)")
        }
        let order = app.buttons.allElementsBoundByIndex.map(\.label).filter { labels.contains($0) }
        XCTAssertEqual(order, labels)
        let screen = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screen.name = name
        screen.lifetime = .keepAlways
        add(screen)
        for button in [first, second] {
            button.tap()
            XCTAssertTrue(app.staticTexts["Last action: \(button.label)"].waitForExistence(timeout: 5), app.debugDescription)
        }
    }

    private func launch(textSize: String, narrow: Bool = false) {
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", textSize] + (narrow ? ["--narrow-window"] : [])
        app.launch()
        XCTAssertTrue(app.staticTexts["Component gallery"].waitForExistence(timeout: 10), app.debugDescription)
        // A swipe would run on past the actions at a large text size, so drag and stop.
        for _ in 0..<40 where !showsActions() {
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: narrow ? 0.86 : 0.97, dy: 0.7))
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -200)),
                       withVelocity: .fast, thenHoldForDuration: 0.2)
        }
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: 1)
        if narrow { XCTAssertEqual(app.scrollViews.firstMatch.frame.width, 320, app.debugDescription) }
        XCTAssertTrue(showsActions(), app.debugDescription)
    }

    private func showsActions() -> Bool {
        // The status bar and the tab bar cover the ends of the page.
        let page = app.frame.insetBy(dx: 0, dy: 100)
        return [first, second].allSatisfy { $0.exists && page.contains($0.frame) }
    }
}
