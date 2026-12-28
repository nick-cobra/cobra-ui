import UIKit
import XCTest

/// A full-screen step flow over a magenta page. The page stays in the window, so nothing of it may be seen or reached.
/// An app that a UI test has launched does not follow a switch to dark; `FullScreenFlowTests` covers that.
final class FullScreenFlowUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")
    private var checks = 0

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
        // A push with fewer than three, as on a busy computer, shows nothing and is tried again.
        var pushes: [Shot] = []
        var settled = 0.0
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
            pushes += push
            settle()
            settled = secondStep(in: capture("second-\(attempt)"))
            isSeen = push.count > 2 && push.contains { (0.05...settled - 0.05).contains(secondStep(in: $0.image)) }
        }
        XCTAssertTrue(isSeen, "A screen shows both steps in a push")
        pushes.forEach { assertCovered($0.image) }
        assertCovered(capture("second"))
        assertPageIsNotReached()

        // The finger rests in the middle of the screen for a second and a half.
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        let middle = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let held = captures("held-swipe") {
            edge.press(forDuration: 0.05, thenDragTo: middle, withVelocity: 300, thenHoldForDuration: 1.5)
        }
        XCTAssertGreaterThan(held.count, 2, "Screens seen during the held swipe")
        let halfway = held.filter { (0.35...0.65).contains(secondStep(in: $0.image) / settled) }.map(\.time)
        XCTAssertGreaterThan((halfway.last ?? 0) - (halfway.first ?? 0), 0.8, "The swipe is held halfway for a while")
        held.forEach { assertCovered($0.image) }
        settle()
        assertCovered(capture("after-swipe"))

        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(app.staticTexts["First shows 0"].waitForExistence(timeout: 20))
        settle()
        app.buttons["Close"].tap()
        settle()
        XCTAssertGreaterThan(magenta(in: capture("closed-again")), 0.5, "The page was there all the time")
    }

    private func settle() { Thread.sleep(forTimeInterval: 1) }

    /// XCTest itself also lists what is under a system alert, so the app follows UIKit's modal marks instead.
    private func assertPageIsNotReached() {
        checks += 1
        app.buttons["Check"].firstMatch.tap()
        let reached = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Reached: \(checks): ' AND label CONTAINS 'Check'")).firstMatch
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

    private struct Shot { let time: TimeInterval; let image: UIImage }

    /// Screenshots taken from another thread for as long as `action` runs.
    private func captures(_ name: String, during action: () -> Void) -> [Shot] {
        let lock = NSLock()
        var shots: [(time: TimeInterval, screen: XCUIScreenshot)] = []
        var running = true
        let finished = expectation(description: name)
        Thread.detachNewThread {
            while lock.withLock({ running }) {
                let shot = XCUIScreen.main.screenshot()
                lock.withLock { shots.append((ProcessInfo.processInfo.systemUptime, shot)) }
            }
            finished.fulfill()
        }
        action()
        lock.withLock { running = false }
        wait(for: [finished], timeout: 20)
        for (index, shot) in shots.enumerated() {
            let attachment = XCTAttachment(screenshot: shot.screen)
            attachment.name = "\(name)-\(index)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        return shots.map { Shot(time: $0.time, image: $0.screen.image) }
    }

    private func magenta(in image: UIImage) -> Double {
        // Also a trace of it over the light steps. Their purple buttons are less red.
        share(of: image, everyPixel: true) { red, green, blue in red - green > 30 && blue - green > 30 }
    }

    private func secondStep(in image: UIImage) -> Double {
        share(of: image) { red, green, blue in green - red > 60 && green - blue > 60 }
    }

    /// The share of pixels that match, on a grid of 200 by 400 unless every pixel counts.
    private func share(of image: UIImage, everyPixel: Bool = false, matching: (Int, Int, Int) -> Bool) -> Double {
        let source = image.cgImage!
        let (width, height) = everyPixel ? (source.width, source.height) : (200, 400)
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        pixels.withUnsafeMutableBytes { bytes in
            let context = CGContext(
                data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            )!
            context.interpolationQuality = .none
            context.draw(source, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        var found = 0
        for index in stride(from: 0, to: pixels.count, by: 4)
        where matching(Int(pixels[index]), Int(pixels[index + 1]), Int(pixels[index + 2])) { found += 1 }
        return Double(found) / Double(width * height)
    }
}
