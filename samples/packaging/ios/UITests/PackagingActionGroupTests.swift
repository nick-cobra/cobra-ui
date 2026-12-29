import XCTest

/// The Action group section of the scrolling Compose Gallery.
final class PackagingActionGroupTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private var report: XCUIElement { app.buttons["Report"] }
    private var complete: XCUIElement { app.buttons["Complete job"] }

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
        XCTAssertEqual(report.frame.minY, complete.frame.minY, accuracy: 0.5)
        XCTAssertEqual(report.frame.width, complete.frame.width, accuracy: 0.5)
        XCTAssertEqual(report.frame.height, complete.frame.height, accuracy: 0.5)
        XCTAssertEqual(complete.frame.minX - report.frame.maxX, 24, accuracy: 0.5)
        checkActions("side by side")
    }

    func testTheActionsAreStackedAndReadableAtTheLargestTextSize() {
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL")
        checkStacked()
        XCTAssertGreaterThan(complete.staticTexts["Complete job"].frame.height, 50, "the text size did not reach the button")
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
        XCTAssertGreaterThan(complete.staticTexts["Complete job"].frame.height, 50, "the text size did not reach the button")
        checkActions("narrow, stacked at the largest text size")
    }

    private func checkStacked() {
        XCTAssertEqual(complete.frame.minY - report.frame.maxY, 24, accuracy: 0.5)
        XCTAssertEqual(report.frame.minX, complete.frame.minX, accuracy: 0.5)
        XCTAssertEqual(report.frame.width, complete.frame.width, accuracy: 0.5)
    }

    /// Both labels are inside their buttons, the declared order is the accessibility order, and each tap reaches its action.
    private func checkActions(_ name: String) {
        for button in [report, complete] {
            let text = button.staticTexts[button.label].frame
            XCTAssertTrue(button.frame.contains(text), "\(text) in \(button.frame)")
        }
        let order = app.buttons.allElementsBoundByIndex.map(\.label).filter { ["Report", "Complete job"].contains($0) }
        XCTAssertEqual(order, ["Report", "Complete job"])
        let screen = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screen.name = name
        screen.lifetime = .keepAlways
        add(screen)
        for button in [report, complete] {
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
        return [report, complete].allSatisfy { $0.exists && page.contains($0.frame) }
    }
}
