import XCTest

/// Native controls that scroll under a fixed Compose header and a fixed Compose bar.
final class ControlsUnderBarsUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private var header: XCUIElement { control(app.buttons, "Header: ") }
    private var bar: XCUIElement { control(app.buttons, "Bar: ") }

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        open(scrolledBy: 0)
    }

    /// The bars are drawn by Compose, and the controls by UIKit over them, so this looks at the pixels.
    func testNoControlIsDrawnOverABar() throws {
        let bars = [("header", header.frame), ("bar", bar.frame)]
        let first = try bars.map { try picture(of: $0.1) }
        let page = app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.7))
        // Each control passes each edge.
        for step in 1...24 {
            page.press(forDuration: 0, thenDragTo: page.withOffset(CGVector(dx: 0, dy: -77)), withVelocity: .slow,
                       thenHoldForDuration: 0.3)
            for (image, (name, frame)) in zip(first, bars) {
                let changed = zip(try picture(of: frame), image).map { abs(Int($0) - Int($1)) }.max()!
                // On iOS 26 the shadow of a button that is wholly visible reaches the bar. It changes a colour by 5 at most.
                XCTAssertLessThan(changed, 10, "the \(name) after \(step) drags")
            }
        }
        XCTAssertTrue(control(app.buttons, "Save 5").exists, "the page did not scroll far enough")
    }

    func testATapOnTheCoveredPartOfAControlReachesTheBar() {
        // Each control is in the middle of a place of 72 points. The page and the bars begin 8 points from the bars' buttons.
        let (top, bottom, middle) = (header.frame.maxY + 8, bar.frame.minY - 8, header.frame.midX)
        for (name, place) in [("Save 3", 12), ("Reminders 3", 16)] {
            let centre = top + CGFloat(place) * 72 + 36
            // How far to scroll so that the control is half over the edge, or wholly over the button of the bar.
            for (position, scrolled, isHeader) in [
                ("half under the header", centre - top, true),
                ("under the header", centre - header.frame.midY, true),
                ("half under the bar", centre - bottom, false),
                ("under the bar", centre - bar.frame.midY, false),
            ] {
                open(scrolledBy: Int(scrolled.rounded()))
                // The control reaches 14 points or more from its centre, so it is there, 12 points into the bar.
                let y = scrolled == centre - top ? top - 12 : scrolled == centre - bottom ? bottom + 12 : centre - scrolled
                app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: middle, dy: y)).tap()
                XCTAssertTrue(app.buttons[isHeader ? "Header: 1 taps" : "Bar: 1 taps"].waitForExistence(timeout: 5), "\(name) \(position)")
                XCTAssertTrue(app.buttons[isHeader ? "Bar: 0 taps" : "Header: 0 taps"].exists, "\(name) \(position)")
                // Back in view, it has its first value.
                let page = app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5))
                page.press(forDuration: 0, thenDragTo: page.withOffset(CGVector(dx: 0, dy: isHeader ? 200 : -200)),
                           withVelocity: .default, thenHoldForDuration: 0.3)
                if name == "Save 3" {
                    XCTAssertTrue(app.buttons["Save 3: 0 taps"].isHittable, "\(name) \(position)")
                } else {
                    XCTAssertEqual(app.switches[name].value as? String, "1", "\(name) \(position)")
                }
            }
        }
    }

    func testEachControlIsFoundOnceAlsoAfterItWasCovered() {
        let kinds: [(XCUIElementQuery, String)] = [
            (app.buttons, "Save 1: 0 taps"), (app.buttons, "Open 1"), (app.buttons, "Share 1"), (app.buttons, "Week 1"),
            (app.buttons, "Month 1"), (app.switches, "Reminders 1"), (app.switches, "Same reminders 1"),
        ]
        func found() -> [Int] {
            kinds.map { $0.matching(NSPredicate(format: "label == %@", $1)).count }
        }
        XCTAssertEqual(found(), kinds.map { _ in 1 })
        let page = app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5))
        // Under the header and back. A control that is wholly outside is not in the tree.
        for distance in [-150.0, -300.0, 300.0, 300.0] {
            page.press(forDuration: 0, thenDragTo: page.withOffset(CGVector(dx: 0, dy: distance)), withVelocity: .default,
                       thenHoldForDuration: 0.3)
            XCTAssertLessThanOrEqual(found().max()!, 1, "after a drag of \(distance)")
            // This one is never wholly outside.
            XCTAssertEqual(app.buttons.matching(NSPredicate(format: "label == 'Save 2: 0 taps'")).count, 1, "after a drag of \(distance)")
        }
        XCTAssertEqual(found(), kinds.map { _ in 1 })
        app.switches["Reminders 1"].tap()
        XCTAssertEqual(app.switches["Reminders 1"].value as? String, "0")
    }

    /// Red, green, blue and alpha of each pixel, from 0 to 255.
    private func picture(of frame: CGRect) throws -> [UInt8] {
        let screen = app.screenshot().image
        let pixels = frame.applying(CGAffineTransform(scaleX: screen.scale, y: screen.scale))
        let image = try XCTUnwrap(screen.cgImage?.cropping(to: pixels))
        var colours = [UInt8](repeating: 0, count: image.width * image.height * 4)
        try colours.withUnsafeMutableBytes { bytes in
            let context = CGContext(
                data: bytes.baseAddress, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: image.width * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            )
            try XCTUnwrap(context).draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        }
        return colours
    }

    private func open(scrolledBy points: Int) {
        app.launchArguments = ["--controls-under-bars", "-scrolled-by", String(points)]
        app.launch()
        XCTAssertTrue(header.waitForExistence(timeout: 10), app.debugDescription)
    }

    private func control(_ query: XCUIElementQuery, _ start: String) -> XCUIElement {
        query.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch
    }
}
