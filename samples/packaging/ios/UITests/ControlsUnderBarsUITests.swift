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

    func testATapAndADragThatStartOnAButtonDoOneThingEach() {
        let button = control(app.buttons, "Save 2")
        button.tap()
        XCTAssertTrue(app.buttons["Save 2: 1 taps"].waitForExistence(timeout: 5))
        let before = button.frame.midY
        let start = button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(forDuration: 0, thenDragTo: start.withOffset(CGVector(dx: 0, dy: -200)), withVelocity: .default,
                    thenHoldForDuration: 0.3)
        XCTAssertLessThan(button.frame.midY, before - 150, "the page did not follow the drag")
        XCTAssertEqual(button.label, "Save 2: 1 taps")
        XCTAssertEqual(header.label, "Header: 0 taps")
    }

    func testVoiceOverFindsEachControlOnceUnlessItIsWhollyCovered() {
        // From the top of the page, each in a place of 72 points.
        let kinds: [(XCUIElementQuery, [String])] = [
            (app.buttons, ["Save 1: 0 taps"]), (app.buttons, ["Open 1"]), (app.buttons, ["Share 1"]),
            (app.buttons, ["Week 1", "Month 1"]), (app.switches, ["Reminders 1"]), (app.switches, ["Same reminders 1"]),
        ]
        func assertFound(_ count: (Int) -> Int, _ state: String) {
            for (place, (query, names)) in kinds.enumerated() {
                for name in names {
                    let found = query.matching(NSPredicate(format: "label == %@", name)).count
                    XCTAssertEqual(found, count(place), "\(name) \(state)")
                }
            }
            // The row is a switch itself. The one that UIKit draws in it is no second one, not even without a name.
            guard count(kinds.count - 1) == 1 else { return }
            let row = app.switches["Same reminders 1"].frame
            let inRow = app.switches.allElementsBoundByIndex.filter { $0.frame.intersects(row) }
            XCTAssertEqual(inRow.count, 1, "the row with a switch \(state)")
        }
        assertFound({ _ in 1 }, "at first")
        for covered in kinds.indices {
            // Its middle is 4 points below the header.
            open(scrolledBy: covered * 72 + 32)
            assertFound({ $0 < covered ? 0 : 1 }, "with \(kinds[covered].1[0]) partly covered")
        }
        open(scrolledBy: kinds.count * 72 + 32)
        assertFound({ _ in 0 }, "when all are covered")
        let page = app.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.4))
        for _ in 1...2 {
            page.press(forDuration: 0, thenDragTo: page.withOffset(CGVector(dx: 0, dy: 300)), withVelocity: .default,
                       thenHoldForDuration: 0.3)
        }
        assertFound({ _ in 1 }, "after it was covered")
        app.switches["Reminders 1"].tap()
        XCTAssertEqual(app.switches["Reminders 1"].value as? String, "0")
    }

#if compiler(>=6.4)
    /// Most of the controls are far outside when VoiceOver starts. It moves on to one before the page has scrolled to it.
    func testVoiceOverReadsEveryControlOfALongPageInOrder() throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        open(scrolledBy: 0)
        let voiceOver = XCUIDevice.shared.voiceOverService
        try voiceOver.enable()
        addTeardownBlock { try? voiceOver.disable() }
        sleep(2)
        var spoken: [String] = []
        while spoken.last?.hasPrefix("Bar:") != true, spoken.count < 60 {
            spoken.append(try voiceOver.moveForward().utterance)
            print("VoiceOver spoke: \(spoken.last!)")
        }
        let controls = (1...6).flatMap { group in
            [
                "Save \(group): 0 taps Button", "Open \(group) Button", "Share \(group) Button",
                "selected Week \(group) Button 1 of 2", "Month \(group) Button 2 of 2",
                "Reminders \(group) Switch button on ", "Same reminders \(group) Switch button on ",
            ]
        }
        XCTAssertEqual(spoken.count, controls.count + 1, "\(spoken)")
        for (heard, name) in zip(spoken, controls + ["Bar: 0 taps Button"]) {
            // Compose can leave out the text of its own row while that scrolls into view, also without a native switch in it.
            let isNamelessRow = name.hasPrefix("Same reminders") && heard.hasPrefix("Switch button on ")
            XCTAssertTrue(heard.hasPrefix(name) || isNamelessRow, "\(name) in \(spoken)")
        }
    }

    func testVoiceOverFindsTheHeaderAndNotTheControlBehindIt() throws {
        guard #available(iOS 27.0, *) else { throw XCTSkip("Controlling VoiceOver needs iOS 27") }
        // "Save 1" is wholly behind the header.
        open(scrolledBy: 64)
        let voiceOver = XCUIDevice.shared.voiceOverService
        try voiceOver.enable()
        addTeardownBlock { try? voiceOver.disable() }
        sleep(2)
        for height in [0.1, 0.5, 0.9] {
            app.buttons["Open 1"].tap()
            XCTAssertEqual(try voiceOver.currentSpeech().utterance, "Open 1 Button")
            header.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: height)).tap()
            XCTAssertEqual(try voiceOver.currentSpeech().utterance, "Header: 0 taps Button", "at \(height) of the header")
        }
    }
#endif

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
