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

        let push = captures("push") { app.buttons["Next"].tap() }
        XCTAssertTrue(app.staticTexts["Second shows 0"].waitForExistence(timeout: 20))
        settle()
        push.forEach(assertCovered)
        assertCovered(capture("second"))
        assertPageIsNotReached()

        // The finger rests in the middle of the screen for a second and a half.
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        let middle = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let held = captures("held-swipe") {
            edge.press(forDuration: 0.05, thenDragTo: middle, withVelocity: 300, thenHoldForDuration: 1.5)
        }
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

    /// The share of magenta pixels, on a grid of 200 by 400.
    private func magenta(in image: UIImage) -> Double {
        let (width, height) = (200, 400)
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let context = CGContext(
            data: &pixels, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )!
        context.interpolationQuality = .none
        context.draw(image.cgImage!, in: CGRect(x: 0, y: 0, width: width, height: height))
        let found = stride(from: 0, to: pixels.count, by: 4).filter {
            Int(pixels[$0]) - Int(pixels[$0 + 1]) > 60 && Int(pixels[$0 + 2]) - Int(pixels[$0 + 1]) > 60
        }
        return Double(found.count) / Double(width * height)
    }
}
