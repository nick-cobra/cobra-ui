import XCTest

/// Uses the real Back button and a real finger on three pages of one native stack.
final class QuickBackUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testFastTapsOnBackCommitEachEntryThatLeft() {
        for count in [2, 3] {
            XCTContext.runActivity(named: "\(count) taps") { _ in
                openChild([])
                if count == 2 { back.doubleTap() } else { back.tap(withNumberOfTaps: count, numberOfTouches: 1) }
                assertShown(app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'committed Child' OR label CONTAINS 'cancelled Child'")).firstMatch)
                // UIKit may ignore a second tap, which leaves Detail on screen.
                let leftBoth = app.navigationBars["List"].waitForExistence(timeout: 2)
                print("Measured: \(count) taps, List on screen \(leftBoth), \(outcomes)")
                if !leftBoth {
                    XCTAssertTrue(app.navigationBars["Detail"].exists, app.debugDescription)
                    assertOutcomes("accepted Child, committed Child at Detail")
                    back.tap()
                }
                assertShown(app.navigationBars["List"])
                assertOutcomes("accepted Child, committed Child at Detail, accepted Detail, committed Detail at List")
            }
        }
    }

    func testOneTapOnBackCommitsOnce() {
        openChild([])
        back.tap()
        assertShown(app.navigationBars["Detail"])
        assertOutcomes("accepted Child, committed Child at Detail")
    }

    func testABackSwipeThatIsCancelledKeepsThePage() {
        openChild([])
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.005, dy: 0.6))
        edge.press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.25, dy: 0.6)),
                   withVelocity: .slow, thenHoldForDuration: 0.5)
        assertOutcomes("accepted Child, cancelled Child")
        XCTAssertTrue(app.navigationBars["Child"].exists, app.debugDescription)
    }

    func testRetiringTheRegistryReturnsBackOnEveryPage() {
        openChild(["--with-bridges"])
        app.buttons["Retire bridges"].tap()
        back.tap()
        assertShown(app.navigationBars["Detail"])
        assertShown(app.buttons["Open Child"])
        back.tap()
        assertShown(app.navigationBars["List"])
        assertOutcomes("accepted Child, committed Child at Detail, accepted Detail, committed Detail at List")
        XCTAssertTrue(app.staticTexts["Asked: 0"].exists, app.debugDescription)
    }

    func testFastTapsAfterReplacingTheRegistryDoNotLeaveAGuardedPage() {
        openChild(["--with-bridges"])
        assertShown(app.staticTexts["Registries that asked: none"])
        keepPicture("1 before any question")
        app.buttons["Replace registry"].tap()
        back.tap(withNumberOfTaps: 3, numberOfTouches: 1)
        assertShown(app.navigationBars["Detail"])
        assertOutcomes("accepted Child, committed Child at Detail")
        XCTAssertFalse(app.navigationBars["List"].waitForExistence(timeout: 2), outcomes)
        print("Measured: 3 taps with a new registry, \(asked)")
        let before = asked
        back.tap()
        XCTAssertTrue(app.navigationBars["Detail"].exists, app.debugDescription)
        XCTAssertNotEqual(asked, before)
        // Child and every tap on Detail asked the new registry, and nothing asked the old one.
        assertRegistries(only: "2", atLeast: 2)
        assertOutcomes("accepted Child, committed Child at Detail")
        keepPicture("3 after the second registry refused")
        // The guard is on the new registry itself: without it, Back leaves and asks nobody.
        let refused = asked
        app.buttons["Retire bridges"].tap()
        back.tap()
        assertShown(app.navigationBars["List"])
        XCTAssertEqual(asked, refused)
        keepPicture("4 after the second registry was retired")
    }

    func testTheFirstRegistryAsksUntilItIsReplaced() {
        openChild(["--with-bridges"])
        back.tap()
        assertShown(app.navigationBars["Detail"])
        back.tap()
        XCTAssertTrue(app.navigationBars["Detail"].exists, app.debugDescription)
        assertShown(app.staticTexts["Asked: 2"])
        assertRegistries(only: "1", atLeast: 2)
        keepPicture("2 after the first registry refused")
    }

    private var back: XCUIElement { app.navigationBars.buttons.firstMatch }

    private var outcomes: String {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Outcomes: '")).firstMatch.label
    }

    private var asked: String {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Asked: '")).firstMatch.label
    }

    private func assertRegistries(only expected: String, atLeast count: Int, line: UInt = #line) {
        let prefix = "Registries that asked: "
        let label = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch.label
        let registries = label.dropFirst(prefix.count).components(separatedBy: ", ")
        XCTAssertGreaterThanOrEqual(registries.count, count, label, line: line)
        XCTAssertEqual(Set(registries), [expected], label, line: line)
    }

    private func keepPicture(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }

    private func openChild(_ arguments: [String]) {
        app.launchArguments = ["--quick-back"] + arguments
        app.launch()
        assertShown(app.navigationBars["List"])
        app.buttons["Open Detail"].tap()
        assertShown(app.navigationBars["Detail"])
        app.buttons["Open Child"].tap()
        assertShown(app.navigationBars["Child"])
        assertShown(app.staticTexts["Outcomes: "])
    }

    private func assertOutcomes(_ expected: String, line: UInt = #line) {
        let shown = app.staticTexts["Outcomes: \(expected)"].waitForExistence(timeout: 10)
        XCTAssertTrue(shown, "Shown instead: \(outcomes)", line: line)
    }

    private func assertShown(_ element: XCUIElement, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), app.debugDescription, line: line)
    }
}
