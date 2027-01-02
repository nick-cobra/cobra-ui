import XCTest

/// Verifies AC2, AC6 and AC7 for CobraSection and CobraListItem on iOS.
final class PackagingListSectionTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        app.launchArguments = ["--settings-section"]
        app.launch()
        XCTAssertTrue(app.otherElements["Account"].waitForExistence(timeout: 20), app.debugDescription)
    }

    /// AC2: real taps on the text and on the switch of a switch row each report one change;
    /// disabled rows report nothing.
    func testRealTapsOnSwitchRowTextAndSwitchAndDisabledRows() {
        let notifications = app.switches["Notifications, One hour before each session"]
        XCTAssertTrue(notifications.waitForExistence(timeout: 10), app.debugDescription)
        XCTAssertEqual(notifications.value as? String, "1", app.debugDescription)

        // Tap the text side (left) of the switch row.
        notifications.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.5)).tap()
        assertStatus(clicks: 0, switches: 1)
        assertSwitchValue(notifications, expected: "0")

        // Tap the native switch side (right) of the switch row.
        notifications.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 0.5))
            .withOffset(CGVector(dx: -30, dy: 0)).tap()
        assertStatus(clicks: 0, switches: 2)
        assertSwitchValue(notifications, expected: "1")

        // Tap a clickable row.
        let profile = app.buttons["Profile, Name, email and photo"]
        XCTAssertTrue(profile.exists, app.debugDescription)
        profile.tap()
        assertStatus(clicks: 1, switches: 2)

        // Disabled clickable row and disabled switch row report nothing.
        let billing = app.buttons["Billing"]
        XCTAssertTrue(billing.exists, app.debugDescription)
        XCTAssertFalse(billing.isEnabled, app.debugDescription)
        billing.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()

        let weekly = app.switches["Weekly digest"]
        XCTAssertTrue(weekly.exists, app.debugDescription)
        XCTAssertFalse(weekly.isEnabled, app.debugDescription)
        weekly.coordinate(withNormalizedOffset: CGVector(dx: 0.15, dy: 0.5)).tap()
        weekly.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 0.5))
            .withOffset(CGVector(dx: -30, dy: 0)).tap()

        assertStatus(clicks: 1, switches: 2)
        assertSwitchValue(weekly, expected: "1")
    }

    /// AC6: platform accessibility tree exposes each row as one element with title, subtitle, value,
    /// role and state, and each section header as a heading.
    func testAccessibilityTreeExposesEachRowAsOneElementAndHeaderAsHeading() {
        // Section header has UIAccessibilityTraitHeader, which XCUI classifies as Other rather than plain StaticText.
        let accountHeaders = app.otherElements.matching(NSPredicate(format: "label == %@", "Account"))
        XCTAssertEqual(accountHeaders.count, 1, app.debugDescription)
        XCTAssertEqual(app.staticTexts.matching(NSPredicate(format: "label == %@", "Account")).count, 0, app.debugDescription)

        // Plain display-only row with subtitle is ONE merged element containing both title and subtitle.
        let plainMatches = app.otherElements.matching(
            NSPredicate(format: "label == %@", "Team details, Read-only summary")
        )
        XCTAssertEqual(plainMatches.count, 1, "Plain row should be one merged element: \(app.debugDescription)")

        // Value row: ONE button element with title as label and value in accessibilityValue (not a separate text).
        let languageButtons = app.buttons.matching(NSPredicate(format: "label == %@", "Language"))
        XCTAssertEqual(languageButtons.count, 1, app.debugDescription)
        XCTAssertEqual(languageButtons.firstMatch.value as? String, "English", app.debugDescription)
        XCTAssertEqual(
            app.staticTexts.matching(NSPredicate(format: "label == %@", "English")).count,
            0,
            "Value must not appear as a second accessibility element"
        )

        // Selected row: ONE button element with selected trait.
        let appearance = app.buttons["Appearance"]
        XCTAssertTrue(appearance.exists, app.debugDescription)
        XCTAssertTrue(appearance.isSelected, "Selected row should have isSelected == true")

        // Disabled row: ONE button element with isEnabled == false and value preserved.
        let billing = app.buttons["Billing"]
        XCTAssertTrue(billing.exists, app.debugDescription)
        XCTAssertFalse(billing.isEnabled, "Disabled row should have isEnabled == false")
        XCTAssertEqual(billing.value as? String, "Managed", app.debugDescription)

        // Switch row: ONE switch element containing title + subtitle, with value "1", and no orphan unnamed switch.
        let notificationsMatches = app.switches.matching(
            NSPredicate(format: "label == %@", "Notifications, One hour before each session")
        )
        XCTAssertEqual(notificationsMatches.count, 1, app.debugDescription)
        let notifications = notificationsMatches.firstMatch
        XCTAssertEqual(notifications.value as? String, "1")
        XCTAssertTrue(notifications.isEnabled)
        XCTAssertEqual(
            app.switches.matching(NSPredicate(format: "label == ''")).count,
            0,
            "Embedded UISwitch must not appear as a separate accessibility element: \(app.debugDescription)"
        )
    }

    /// AC7: vertical drag starting directly on the switch of a row scrolls the page and changes nothing.
    func testVerticalDragStartingOnSwitchScrollsAndChangesNothing() {
        let notifications = app.switches["Notifications, One hour before each session"]
        XCTAssertTrue(notifications.waitForExistence(timeout: 10), app.debugDescription)
        assertSwitchValue(notifications, expected: "1")

        // Drag up (scroll down) and drag down (scroll back) starting on the UISwitch at the trailing edge.
        for distance in [-140.0, 140.0, -140.0, 140.0] {
            let startY = notifications.frame.minY
            let from = notifications.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 0.5))
                .withOffset(CGVector(dx: -30, dy: 0))
            from.press(
                forDuration: 0,
                thenDragTo: from.withOffset(CGVector(dx: 0, dy: distance)),
                withVelocity: .default,
                thenHoldForDuration: 0.25
            )
            Thread.sleep(forTimeInterval: 0.25)
            let moved = notifications.frame.minY - startY
            XCTAssertGreaterThan(
                distance > 0 ? moved : -moved,
                40,
                "Expected page to scroll for vertical drag \(distance), moved \(moved)"
            )
            assertStatus(clicks: 0, switches: 0)
            assertSwitchValue(notifications, expected: "1")
        }
    }

    private func assertStatus(clicks: Int, switches: Int) {
        let text = "Section clicks: \(clicks), switch changes: \(switches)"
        XCTAssertTrue(app.staticTexts[text].waitForExistence(timeout: 5), "Expected '\(text)' in \(app.debugDescription)")
    }

    private func assertSwitchValue(_ element: XCUIElement, expected: String) {
        let predicate = NSPredicate(format: "value == %@", expected)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        XCTAssertEqual(XCTWaiter.wait(for: [expectation], timeout: 5), .completed, "\(element.label) value != \(expected)")
    }
}
