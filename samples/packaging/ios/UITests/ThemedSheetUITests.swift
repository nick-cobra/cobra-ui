import XCTest

/// Sheets and steps that the page opens without an environment.
final class ThemedSheetUITests: XCTestCase {
    private let app = XCUIApplication(bundleIdentifier: "cobra.sample")

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    func testAnOpenSheetFollowsThePagesThemeAndKeepsTypedText() { typeAndChange("sheet") }

    func testAnOpenStepFollowsThePagesThemeAndKeepsTypedText() { typeAndChange("steps") }

    private func typeAndChange(_ surface: String) {
        for theme in ["cobra", "material"] {
            app.launchArguments = ["--themed-sheet", surface, theme]
            app.launch()
            let field = app.textFields.firstMatch.exists ? app.textFields.firstMatch : app.textViews.firstMatch
            let change = app.buttons["Light or dark"]
            XCTAssertTrue(change.waitForExistence(timeout: 20), app.debugDescription)
            field.tap()
            field.typeText("Typed")
            let wasDark = isDark(capture("\(surface)-\(theme)-typed"), beside: change)
            for change in 1...2 {
                app.buttons["Light or dark"].tap()
                let expected = change == 1 ? !wasDark : wasDark
                let deadline = Date.now + 10
                var image = capture("\(surface)-\(theme)-\(change)")
                while isDark(image, beside: app.buttons["Light or dark"]) != expected, Date.now < deadline {
                    image = capture("\(surface)-\(theme)-\(change)")
                }
                XCTAssertEqual(isDark(image, beside: app.buttons["Light or dark"]), expected, "\(surface) in \(theme)")
                XCTAssertEqual(field.value as? String, "Typed", "\(surface) in \(theme)")
            }
        }
    }

    private func capture(_ name: String) -> UIImage {
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        return shot.image
    }

    /// The ground of the sheet, right of the button.
    private func isDark(_ image: UIImage, beside button: XCUIElement) -> Bool {
        let frame = button.frame
        let scale = CGFloat(image.cgImage!.width) / app.frame.width
        let point = CGRect(x: (app.frame.width - 40) * scale, y: frame.midY * scale, width: 1, height: 1)
        let pixel = image.cgImage!.cropping(to: point)!
        var bytes = [UInt8](repeating: 0, count: 4)
        bytes.withUnsafeMutableBytes { buffer in
            let context = CGContext(
                data: buffer.baseAddress, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            )!
            context.draw(pixel, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        }
        return Int(bytes[0]) + Int(bytes[1]) + Int(bytes[2]) < 384
    }
}
