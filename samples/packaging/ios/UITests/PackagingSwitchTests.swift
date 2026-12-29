import XCTest

/// The Native switches section of the scrolling Compose Gallery.
final class PackagingSwitchTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        app.launch()
        reveal(app.switches["Weekly report"])
    }

    func testATapAndADragOfTheThumbEachReportOneChange() {
        assertSwitch("Reminders", on: true)
        app.switches["Reminders"].tap()
        assertSwitch("Reminders", on: false, changes: 1)
        drag(app.switches["Reminders"], from: 0.25, by: 40)
        assertSwitch("Reminders", on: true, changes: 2)
        drag(app.switches["Reminders"], from: 0.75, by: -40)
        assertSwitch("Reminders", on: false, changes: 3)
        // On the switch, at the end of the row.
        let row = app.switches["Show completed tasks"]
        row.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 0.5)).withOffset(CGVector(dx: -30, dy: 0)).tap()
        assertSwitch("Show completed tasks", on: true, changes: 4)
        row.coordinate(withNormalizedOffset: CGVector(dx: 0.1, dy: 0.5)).tap()
        assertSwitch("Show completed tasks", on: false, changes: 5)
    }

    func testTheAppKeepsItsValueAndADisabledSwitchReportsNothing() {
        app.switches["Locked"].tap()
        assertSwitch("Locked", on: false, changes: 1)
        for (name, on) in [("Backup", true), ("Roaming", false), ("Weekly report", true)] {
            app.switches[name].coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            assertSwitch(name, on: on, changes: 1)
        }
    }

    /// Several times, because UIKit's switch and the page can both want the drag.
    func testAVerticalDragFromASwitchScrollsAndChangesNothing() {
        for (name, value) in [("Reminders", true), ("Show completed tasks", false)] {
            let control = app.switches[name]
            for distance in [100.0, -100.0, 100.0, -100.0, 100.0, -100.0] {
                let start = control.frame.minY
                let from = control.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 0.5)).withOffset(CGVector(dx: -30, dy: 0))
                from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: distance)),
                           withVelocity: .default, thenHoldForDuration: 0.3)
                Thread.sleep(forTimeInterval: 0.3)
                let moved = control.frame.minY - start
                XCTAssertGreaterThan(distance > 0 ? moved : -moved, 50, "\(name) moved \(moved) for a drag of \(distance)")
                assertSwitch(name, on: value, changes: 0)
            }
        }
    }

    /// The switch is 28 or 31 points high, and 44 points take the tap.
    func testATapJustAboveOrBelowTheSwitchCounts() {
        let control = app.switches["Reminders"]
        let frame = control.frame
        let origin = control.coordinate(withNormalizedOffset: .zero)
        origin.withOffset(CGVector(dx: frame.width / 2, dy: -5)).tap()
        assertSwitch("Reminders", on: false, changes: 1)
        origin.withOffset(CGVector(dx: frame.width / 2, dy: frame.height + 5)).tap()
        assertSwitch("Reminders", on: true, changes: 2)
    }

    func testEachSwitchIsOneElementWithItsValue() {
        keepScreen("switches")
        let all: [(String, Bool, Bool)] = [
            ("Reminders", true, true), ("Sounds", false, true), ("Backup", true, false), ("Roaming", false, false),
            ("Purple", true, true), ("Locked", false, true),
            ("Show completed tasks", false, true), ("Weekly report", true, false),
        ]
        for (name, on, enabled) in all {
            let found = app.switches.matching(NSPredicate(format: "label == %@", name))
            XCTAssertEqual(found.count, 1, "\(name): \(app.debugDescription)")
            XCTAssertEqual(found.firstMatch.value as? String, on ? "1" : "0", name)
            XCTAssertEqual(found.firstMatch.isEnabled, enabled, name)
        }
        // None without a name: the switch inside a row is not an element of its own.
        XCTAssertEqual(app.switches.matching(NSPredicate(format: "label == ''")).count, 0, app.debugDescription)
    }

    /// UIKit can draw another colour than it reports, so this looks at the pixels.
    func testASwitchThatIsOnHasTheAccentOfTheAppOrGreen() throws {
        let green = { (red: Int, green: Int, blue: Int) in green > red + 60 && green > blue + 60 }
        let purple = { (red: Int, green: Int, blue: Int) in red > green + 60 && blue > green + 60 }
        for (name, isGreen, isPurple) in [("Reminders", true, false), ("Purple", false, true), ("Sounds", false, false)] {
            let image = app.switches[name].screenshot().image
            XCTAssertEqual(try pixels(in: image, where: green) > 300, isGreen, "\(name) green")
            XCTAssertEqual(try pixels(in: image, where: purple) > 300, isPurple, "\(name) purple")
        }
    }

    private func assertSwitch(_ name: String, on: Bool, changes: Int? = nil) {
        if let changes {
            XCTAssertTrue(app.staticTexts["Switch changes: \(changes)"].waitForExistence(timeout: 5), app.debugDescription)
        }
        let value = NSPredicate(format: "value == %@", on ? "1" : "0")
        let shown = XCTNSPredicateExpectation(predicate: value, object: app.switches[name])
        XCTAssertEqual(XCTWaiter.wait(for: [shown], timeout: 5), .completed, "\(name) is not \(on ? "on" : "off")")
    }

    private func drag(_ control: XCUIElement, from share: CGFloat, by distance: CGFloat) {
        let from = control.coordinate(withNormalizedOffset: CGVector(dx: share, dy: 0.5))
        from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: distance, dy: 0)),
                   withVelocity: .default, thenHoldForDuration: 0)
    }

    private func pixels(in image: UIImage, where matches: (Int, Int, Int) -> Bool) throws -> Int {
        let source = try XCTUnwrap(image.cgImage)
        let space = try XCTUnwrap(CGColorSpace(name: CGColorSpace.sRGB))
        var bytes = [UInt8](repeating: 0, count: source.width * source.height * 4)
        try bytes.withUnsafeMutableBytes { buffer in
            let context = try XCTUnwrap(CGContext(
                data: buffer.baseAddress, width: source.width, height: source.height, bitsPerComponent: 8,
                bytesPerRow: source.width * 4, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ))
            context.draw(source, in: CGRect(x: 0, y: 0, width: source.width, height: source.height))
        }
        return stride(from: 0, to: bytes.count, by: 4).count {
            matches(Int(bytes[$0]), Int(bytes[$0 + 1]), Int(bytes[$0 + 2]))
        }
    }

    private func reveal(_ element: XCUIElement) {
        XCTAssertTrue(app.staticTexts["Component gallery"].waitForExistence(timeout: 20), app.debugDescription)
        let limit = app.frame.height * 0.8
        // Short drags that stop before they let go, so that the element does not fly past.
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.97, dy: 0.6))
        for _ in 0..<60 where !(element.exists && element.isHittable && element.frame.maxY < limit) {
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -70)),
                       withVelocity: .default, thenHoldForDuration: 0.1)
        }
        XCTAssertTrue(element.isHittable, app.debugDescription)
    }

    private func keepScreen(_ name: String) {
        Thread.sleep(forTimeInterval: 1)
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
