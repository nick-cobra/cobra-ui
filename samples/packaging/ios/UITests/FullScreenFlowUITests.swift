import UIKit
import XCTest

/// A full-screen step flow over a magenta page. The page stays in the window, so nothing of it may be seen or reached.
/// An app that a UI test has launched does not follow a switch to dark; `FullScreenFlowTests` covers that.
final class FullScreenFlowUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testThePageBelowIsNeitherSeenNorReached() {
        app.launchArguments = ["--full-screen-flow"]
        app.launch()
        let page = app.buttons["The page below"]
        XCTAssertTrue(page.waitForExistence(timeout: 20))
        XCTAssertGreaterThan(magenta(in: capture("closed")), 0.5, "The colour is found where it shows")

        page.tap()
        XCTAssertTrue(app.buttons["Next"].waitForExistence(timeout: 20))
        settle()
        assertCovered(capture("first"))
        assertPageIsNotReached()

        // Screenshots come about four times a second, so one push can pass between two of them.
        var isSeen = false
        for attempt in 1...6 where !isSeen {
            if attempt > 1 {
                app.navigationBars.buttons.firstMatch.tap()
                XCTAssertTrue(app.staticTexts["First shows 0"].waitForExistence(timeout: 20))
                settle()
            }
            let push = captures("push-\(attempt)") {
                app.buttons["Next"].tap()
                Thread.sleep(forTimeInterval: 1)
            }
            push.forEach(assertCovered)
            isSeen = push.contains { (0.05...0.8).contains(secondStep(in: $0)) }
        }
        XCTAssertTrue(isSeen, "A screen shows both steps in a push")
        settle()
        assertCovered(capture("second"))
        assertPageIsNotReached()

        // The finger rests in the middle of the screen for a second and a half.
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        let middle = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let held = captures("held-swipe") {
            edge.press(forDuration: 0.05, thenDragTo: middle, withVelocity: 300, thenHoldForDuration: 1.5)
        }
        XCTAssertGreaterThan(held.count { (0.3...0.6).contains(secondStep(in: $0)) }, 1, "The swipe is held halfway")
        held.forEach(assertCovered)
        settle()
        assertCovered(capture("after-swipe"))
    }

    private func settle() { Thread.sleep(forTimeInterval: 1) }

    /// XCTest itself also lists what is under a system alert, so the app follows UIKit's modal marks instead.
    private func assertPageIsNotReached() {
        app.buttons["Check"].firstMatch.tap()
        let reached = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Reached: ' AND label CONTAINS 'Check'")).firstMatch
        XCTAssertTrue(reached.waitForExistence(timeout: 20), "The step itself is reached")
        let (modal, all) = (reached.label.components(separatedBy: "; all: ").first ?? "", reached.label)
        XCTAssertFalse(modal.contains("The page below"), modal)
        XCTAssertTrue(all.hasSuffix("; all: The page below"), "The search finds the page where UIKit's marks are ignored: \(all)")
    }

    private func assertCovered(_ screen: UIImage) {
        XCTAssertEqual(magenta(in: screen), 0, "The page below shows")
    }

    private func capture(_ name: String) -> UIImage {
        let screenshot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        return screenshot.image
    }

    /// Screenshots taken from another thread for as long as `action` runs.
    private func captures(_ name: String, during action: () -> Void) -> [UIImage] {
        let lock = NSLock()
        var shots: [XCUIScreenshot] = []
        var running = true
        let finished = expectation(description: name)
        Thread.detachNewThread {
            while lock.withLock({ running }) {
                let shot = XCUIScreen.main.screenshot()
                lock.withLock { shots.append(shot) }
            }
            finished.fulfill()
        }
        action()
        lock.withLock { running = false }
        wait(for: [finished], timeout: 20)
        XCTAssertGreaterThan(shots.count, 2, "Screens seen during \(name)")
        for (index, shot) in shots.enumerated() {
            let attachment = XCTAttachment(screenshot: shot)
            attachment.name = "\(name)-\(index)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        return shots.map(\.image)
    }

    private func magenta(in image: UIImage) -> Double {
        share(of: image) { red, green, blue in red - green > 60 && blue - green > 60 }
    }

    private func secondStep(in image: UIImage) -> Double {
        share(of: image) { red, green, blue in green - red > 60 && green - blue > 60 }
    }

    /// The share of pixels that match, on a grid of 200 by 400.
    private func share(of image: UIImage, matching: (Int, Int, Int) -> Bool) -> Double {
        let (width, height) = (200, 400)
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        pixels.withUnsafeMutableBytes { bytes in
            let context = CGContext(
                data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            )!
            context.interpolationQuality = .none
            context.draw(image.cgImage!, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        let found = stride(from: 0, to: pixels.count, by: 4).filter {
            matching(Int(pixels[$0]), Int(pixels[$0 + 1]), Int(pixels[$0 + 2]))
        }
        return Double(found.count) / Double(width * height)
    }
}
