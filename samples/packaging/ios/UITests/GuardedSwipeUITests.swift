import XCTest

/// Drags a real finger over a guarded page. From iOS 26 a Back swipe can start anywhere on the page.
final class GuardedSwipeUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private var taps = 0

    override func setUpWithError() throws {
        try super.setUpWithError()
        guard #available(iOS 26.0, *) else { throw XCTSkip("Before iOS 26 only the edge starts a Back swipe") }
    }

    func testOneEdgeSwipeOnlyClosesThePanelAndTheNextOneLeaves() {
        open(bridge: "child", guard: "panel", content: "plain")
        drag(from: 0.01 * width)
        assertPage(requests: 1, panel: "closed")
        drag(from: 0.01 * width)
        assertLeft(requests: 2, panel: "closed")
    }

    func testTheChildBridgeAsksOnceFromTheEdgeAndFromTheMiddle() {
        // UIKit often returns the page after a drag from the middle that rests first, also without a bridge.
        for (start, rest) in [(0.01, 0.3), (0.4, 0)] {
            XCTContext.runActivity(named: "from \(start)") { _ in
                open(bridge: "child", guard: "allow", content: "plain")
                drag(from: start * width, to: 0.98, rest: rest)
                assertLeft(requests: 1)
                open(bridge: "child", guard: "refuse", content: "plain")
                drag(from: start * width, to: 0.98, rest: rest)
                assertPage(requests: 1)
            }
        }
    }

    func testAnEdgeSwipeOverAListLeavesThroughTheChildBridgeOnce() {
        for content in ["column", "scrolled-row"] {
            XCTContext.runActivity(named: content) { _ in
                open(bridge: "child", guard: "allow", content: content)
                drag(from: 0.01 * width)
                assertLeft(requests: 1)
            }
        }
    }

    func testScrollingARowBackDoesNotAskTheSystemBridge() { scrollRowBack(bridge: "system") }
    func testScrollingARowBackDoesNotAskTheChildBridge() { scrollRowBack(bridge: "child") }
    func testScrollingARowBackDoesNotLeaveAPageWithoutABridge() { scrollRowBack(bridge: "none") }

    func testNoDragOverARowLeavesWithoutAskingTheSystemBridge() { dragFromNearTheEdge(bridge: "system") }
    func testNoDragOverARowLeavesWithoutAskingTheChildBridge() { dragFromNearTheEdge(bridge: "child") }
    func testTheSameDragsWithoutABridgeLeaveAndScrollInTheSamePlaces() { dragFromNearTheEdge(bridge: "none") }

    func testTheSystemBridgeStillAsksWhereNothingScrollsBack() { swipeWhereNothingScrollsBack(bridge: "system") }
    func testTheChildBridgeStillAsksWhereNothingScrollsBack() { swipeWhereNothingScrollsBack(bridge: "child") }

    private func scrollRowBack(bridge: String) {
        for flick in [false, true] {
            XCTContext.runActivity(named: flick ? "flick" : "slow drag") { _ in
                open(bridge: bridge, guard: "panel", content: "scrolled-row")
                drag(from: 0.2 * width, flick: flick)
                assertPage(requests: 0)
                XCTAssertLessThan(offset, 600, "The row did not scroll")
            }
        }
    }

    private func dragFromNearTheEdge(bridge: String) {
        // Measured over a scrolled row on the simulators with iOS 26.5 and 27.0: a drag from 4 points started UIKit's own
        // edge swipe, and one from 5 points scrolled the row. UIKit does not publish the width of its edge area.
        for start in [4.0, 5, 15, 25, 35, 45, 65] {
            XCTContext.runActivity(named: "from \(start) points") { _ in
                open(bridge: bridge, guard: "allow", content: "scrolled-row")
                drag(from: start)
                let requests = bridge != "none" && start <= 24 ? 1 : 0
                if start == 4 { return assertLeft(requests: requests) }
                settle()
                print("Measured: \(bridge) bridge, from \(start) points: \(status), offset \(offset)")
                XCTAssertEqual(status, "Requests \(requests), releases 0, exits 0, panel open")
                XCTAssertLessThan(offset, 600, "The row did not scroll")
            }
        }
    }

    private func swipeWhereNothingScrollsBack(bridge: String) {
        for content in ["row", "column", "plain"] {
            XCTContext.runActivity(named: content) { _ in
                open(bridge: bridge, guard: "refuse", content: content)
                drag(from: 0.2 * width)
                // Only the system bridge defers an answer.
                assertPage(requests: 1, releases: bridge == "system" ? 1 : 0)
            }
        }
    }

    private var width: CGFloat { app.windows.firstMatch.frame.width }
    private var status: String { app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Requests '")).firstMatch.label }
    private var offset: Int {
        let label = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Offset: '")).firstMatch.label
        return Int(label.dropFirst("Offset: ".count)) ?? .max
    }

    private func open(bridge: String, guard policy: String, content: String) {
        app.launchArguments = ["--guarded-swipe", "-bridge", bridge, "-guard", policy, "-content", content]
        app.launch()
        taps = 0
        assertShown(app.navigationBars["Page"])
        assertShown(app.staticTexts[content == "scrolled-row" ? "Offset: 600" : "Offset: 0"])
    }

    /// Starts at a distance in points and ends at a part of the width, over the content.
    /// Over a scrolled row, UIKit takes a drag for an edge swipe only when the finger rests first.
    private func drag(from start: CGFloat, to end: CGFloat = 0.9, rest: TimeInterval = 0.3, flick: Bool = false) {
        let frame = app.descendants(matching: .any)["Content"].firstMatch.frame
        let origin = app.coordinate(withNormalizedOffset: .zero)
        origin.withOffset(CGVector(dx: start, dy: frame.midY)).press(
            forDuration: flick ? 0 : rest, thenDragTo: origin.withOffset(CGVector(dx: end * width, dy: frame.midY)),
            withVelocity: flick ? .fast : .slow, thenHoldForDuration: flick ? 0 : 0.1
        )
    }

    private func assertPage(requests: Int, releases: Int = 0, panel: String = "open", line: UInt = #line) {
        settle()
        XCTAssertEqual(status, "Requests \(requests), releases \(releases), exits 0, panel \(panel)", line: line)
        XCTAssertTrue(app.navigationBars["Page"].exists, app.debugDescription, line: line)
    }

    private func assertLeft(requests: Int, panel: String = "open", line: UInt = #line) {
        assertShown(app.navigationBars["Start"], line: line)
        settle()
        XCTAssertEqual(status, "Requests \(requests), releases 0, exits 1, panel \(panel)", line: line)
    }

    /// The page counts this tap only when the Back gestures and the page change have ended.
    private func settle() {
        app.buttons["Taps: \(taps)"].firstMatch.tap()
        taps += 1
        assertShown(app.buttons["Taps: \(taps)"])
    }

    private func assertShown(_ element: XCUIElement, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), app.debugDescription, line: line)
    }
}
