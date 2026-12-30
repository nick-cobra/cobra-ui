import XCTest

/// The Typography section of the scrolling Compose Gallery.
final class PackagingTypographyTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private let samples = [
        "Large title for club news",
        "Title 1 for match day",
        "Title for the week ahead",
        "Title 3 for team news",
        "Headline for the next session",
        "Body text for the session notes",
        "Callout for the next match",
        "Secondary text for the details",
        "Caption text for the time and place",
        "Caption 2 for the pitch number",
    ]

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        let device = XCUIDevice.shared
        if device.orientation != .portrait {
            device.orientation = .portrait
        }
    }

    func testEveryStyleShowsAtTheDefaultTextSize() {
        launch(textSize: "UICTContentSizeCategoryL")
        for (current, next) in [("System", "Light"), ("Light", "Dark")] {
            changeAppearance(from: current, to: next)
            for sample in samples { reveal(sample) }
            for sample in samples { XCTAssertTrue(shows(sample), "the capture does not show all of \(sample)") }
            keepScreen("typography in \(next)")
            returnToTop()
        }
    }

    func testEveryStyleShowsAtXXXL() {
        launch(textSize: "UICTContentSizeCategoryXXXL")
        let batches = [
            ("part 1", Array(samples[0..<3])),
            ("part 2", Array(samples[3..<6])),
            ("part 3", Array(samples[6..<10])),
        ]
        for (current, next) in [("System", "Light"), ("Light", "Dark")] {
            changeAppearance(from: current, to: next)
            for (label, batch) in batches {
                for sample in batch { reveal(sample) }
                for sample in batch { XCTAssertTrue(shows(sample), "the capture does not show all of \(sample)") }
                keepScreen("typography at XXXL \(label) in \(next)")
            }
            returnToTop()
        }
    }

    func testEveryStyleWrapsAtTheLargestTextSize() {
        launch(textSize: "UICTContentSizeCategoryAccessibilityXXXL")
        for (current, next) in [("System", "Light"), ("Light", "Dark")] {
            changeAppearance(from: current, to: next)
            reveal("Text styles")
            // On one line, about 75 points high, no word of the heading can break.
            XCTAssertLessThan(app.staticTexts["Text styles"].frame.height, 100)
            keepScreen("heading at the largest text size in \(next)")
            for sample in samples {
                reveal(sample)
                let frame = app.staticTexts[sample].frame
                XCTAssertLessThanOrEqual(frame.width, 272.5, sample)
                // One line of the largest style is about 72 points high at this size.
                XCTAssertGreaterThan(frame.height, 90, "\(sample) does not wrap")
                keepScreen("\(sample) at the largest text size in \(next)")
            }
            returnToTop()
        }
    }

    private func launch(textSize: String) {
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", textSize]
        app.launch()
        XCTAssertTrue(app.staticTexts["Component gallery"].waitForExistence(timeout: 10), app.debugDescription)
    }

    private func changeAppearance(from current: String, to next: String) {
        let button = app.buttons["Gallery appearance: \(current)"]
        XCTAssertTrue(button.waitForExistence(timeout: 5), app.debugDescription)
        button.tap()
        XCTAssertTrue(app.buttons["Gallery appearance: \(next)"].waitForExistence(timeout: 5), app.debugDescription)
        settle()
    }

    private func reveal(_ sample: String) {
        let text = app.staticTexts[sample]
        // A swipe would run on past the sample at a large text size, so drag and stop.
        for _ in 0..<40 where text.exists && !shows(sample) {
            let distance = min(max(text.frame.midY - app.frame.midY, -300), 300)
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.97, dy: 0.5))
                .withOffset(CGVector(dx: 0, dy: distance / 2))
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -distance)),
                       withVelocity: .fast, thenHoldForDuration: 0.2)
        }
        settle()
        XCTAssertTrue(shows(sample), app.debugDescription)
    }

    private func shows(_ sample: String) -> Bool {
        let text = app.staticTexts[sample]
        // The tab bar covers the end of the page.
        return text.exists && app.frame.insetBy(dx: 0, dy: 100).contains(text.frame)
    }

    private func returnToTop() {
        let title = app.staticTexts["Component gallery"]
        for _ in 0..<40 where !(title.exists && title.frame.minY > 40) {
            app.swipeDown()
        }
        settle()
    }

    private func keepScreen(_ name: String) {
        let screen = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screen.name = name
        screen.lifetime = .keepAlways
        add(screen)
    }

    private func settle() {
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "settle")], timeout: 1)
    }
}
