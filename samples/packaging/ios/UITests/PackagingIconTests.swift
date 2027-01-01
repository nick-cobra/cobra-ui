import XCTest

/// Icons in the menu and the buttons of the scrolling Compose Gallery.
final class PackagingIconTests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        app.launch()
    }

    func testTheMenuShowsItsIconsAndReadsEachItemOnce() {
        let menu = app.buttons["Native menu"]
        // High on the screen, so that the menu opens below it.
        reveal(menu, above: 0.4)
        menu.tap()
        XCTAssertTrue(app.buttons["Manual"].waitForExistence(timeout: 5), app.debugDescription)
        for label in ["Manual", "Title", "Rename workspace", "Remove second task"] {
            XCTAssertEqual(app.buttons.matching(NSPredicate(format: "label == %@", label)).count, 1, app.debugDescription)
        }
        keepScreen("menu with icons")
        app.buttons["Title"].tap()
        XCTAssertTrue(app.staticTexts["Sort: Title"].waitForExistence(timeout: 5))
    }

    func testEachButtonWithAnIconIsOneElement() {
        reveal(app.buttons["Post"])
        keepScreen("buttons with icons")
        let ready = ["Share", "Send", "Clear", "Delete", "Rename", "Erase"]
        for label in ready + ["Export", "Empty", "Submit", "Wipe", "Edit", "Post"] {
            for button in [label, "\(label) list"] {
                let found = app.buttons.matching(NSPredicate(format: "label == %@", button))
                XCTAssertEqual(found.count, 1, "\(button): \(app.debugDescription)")
                XCTAssertEqual(found.firstMatch.images.count, 0, "\(button) has an element for its icon")
                XCTAssertEqual(app.buttons[button].isEnabled, ready.contains(label), button)
            }
        }
    }

    /// Glass can draw an icon in another colour than UIKit reports, so this looks at the pixels.
    func testAnIconHasTheColourOfItsRole() throws {
        reveal(app.buttons["Post"])
        for (label, red) in [("Clear", true), ("Share", false), ("Erase", true), ("Rename", false)] {
            let count = try redPixels(in: app.buttons[label].screenshot().image)
            XCTAssertEqual(count > 100, red, "\(label) has \(count) red pixels")
        }
        // A busy button shows its spinner in the middle, and nothing where its icon was.
        XCTAssertGreaterThan(try whitePixelsAtTheIcon(in: app.buttons["Send list"].screenshot().image), 50)
        XCTAssertEqual(try whitePixelsAtTheIcon(in: app.buttons["Post list"].screenshot().image), 0)
    }

    private func redPixels(in image: UIImage) throws -> Int {
        try pixels(in: image) { _, _, red, green, blue in red > green + 100 && red > blue + 100 }
    }

    private func whitePixelsAtTheIcon(in image: UIImage) throws -> Int {
        try pixels(in: image) { x, y, red, green, blue in
            (0.12..<0.33).contains(x) && (0.25..<0.75).contains(y) && min(red, green, blue) > 235
        }
    }

    /// Counts pixels by their place, from 0 to 1, and their colour.
    private func pixels(in image: UIImage, where matches: (Double, Double, Int, Int, Int) -> Bool) throws -> Int {
        let source = try XCTUnwrap(image.cgImage)
        var bytes = [UInt8](repeating: 0, count: source.width * source.height * 4)
        let context = try XCTUnwrap(CGContext(
            data: &bytes, width: source.width, height: source.height, bitsPerComponent: 8, bytesPerRow: source.width * 4,
            space: try XCTUnwrap(CGColorSpace(name: CGColorSpace.sRGB)), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ))
        context.draw(source, in: CGRect(x: 0, y: 0, width: source.width, height: source.height))
        return (0..<source.width * source.height).count { index in
            let x = Double(index % source.width) / Double(source.width)
            let y = Double(index / source.width) / Double(source.height)
            return matches(x, y, Int(bytes[index * 4]), Int(bytes[index * 4 + 1]), Int(bytes[index * 4 + 2]))
        }
    }

    private func reveal(_ element: XCUIElement, above share: CGFloat = 0.8) {
        XCTAssertTrue(app.staticTexts["Component gallery"].waitForExistence(timeout: 20), app.debugDescription)
        let limit = app.frame.height * share
        // Short drags that stop before they let go, so that the element does not fly past.
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.97, dy: 0.6))
        for _ in 0..<60 where !(element.exists && element.isHittable && element.frame.maxY < limit) {
            from.press(forDuration: 0, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -70)),
                       withVelocity: .default, thenHoldForDuration: 0.1)
        }
        XCTAssertTrue(element.isHittable, app.debugDescription)
    }

    private func keepScreen(_ name: String) {
        // The menu and the page come to rest.
        Thread.sleep(forTimeInterval: 1)
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
