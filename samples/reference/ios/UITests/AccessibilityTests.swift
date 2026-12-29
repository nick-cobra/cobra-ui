import XCTest

/// Audits the five screens in light and dark, and keeps a capture of each one and of the main states.
final class AccessibilityTests: ReferenceTestCase {
    func testEveryScreenPassesTheAuditInLight() throws { try auditEveryScreen("light") }

    func testEveryScreenPassesTheAuditInDark() throws { try auditEveryScreen("dark") }

    /// The app is told its appearance at launch. `XCUIDevice.appearance` can leave a new simulator unchanged.
    private func auditEveryScreen(_ name: String) throws {
        guard #available(iOS 17.0, *) else { throw XCTSkip("The accessibility audit needs iOS 17") }
        continueAfterFailure = true
        launch(serviceDelayMilliseconds: 2_000, appearance: name)
        assertShown(app.buttons["Sign in"])
        XCTAssertEqual(isScreenDark(), name == "dark", "The app is not shown in \(name), so this would audit the wrong colours")
        try audit("1-sign-in-\(name)")
        signIn("alex@example.com", "wrong")
        assertShown(text(Self.signInError))
        capture("6-sign-in-error-\(name)")
        replaceText(in: field("Password"), with: "garden-42")
        tapRevealed(app.buttons["Sign in"])
        assertShown(row("Water the garden"))
        try audit("2-tasks-\(name)")
        openTask()
        try audit("3-task-detail-\(name)")
        app.buttons["Edit"].tap()
        assertShown(field("Title"))
        try audit("4-edit-task-\(name)")
        replaceText(in: field("Title"), with: "Fail to save")
        tapRevealed(app.buttons["Save"])
        assertShown(app.buttons["Saving"])
        capture("7-running-save-\(name)")
        assertShown(text(Self.saveError))
        capture("8-failed-save-\(name)")
        backButton.tap()
        assertShown(app.alerts["Discard changes?"])
        capture("9-discard-question-\(name)")
        app.alerts.buttons["Discard"].tap()
        assertShown(app.buttons["Edit"])
        app.tabBars.buttons["Account"].tap()
        assertShown(app.buttons["Sign out"])
        try audit("5-account-\(name)")
    }

    /// Averages the screen, which is mostly background.
    private func isScreenDark() -> Bool {
        guard let image = XCUIScreen.main.screenshot().image.cgImage else { return false }
        let average = drawnBytes(of: image, width: 1, height: 1, bytesPerPixel: 1, space: CGColorSpaceCreateDeviceGray(), alpha: .none)
        return average[0] < 128
    }

    @available(iOS 17.0, *)
    private func audit(_ name: String) throws {
        Thread.sleep(forTimeInterval: 0.7)
        capture(name)
        try app.performAccessibilityAudit { issue in
            // The audit works out the colour of a native title from the device's appearance, not the app's. Measure it instead.
            if issue.auditType == .contrast, let title = issue.element, self.isNavigationTitle(title), self.measuredContrast(of: title) >= 4.5 {
                return true
            }
            print("AUDIT \(name): \(issue.compactDescription) | \(issue.detailedDescription) | \(issue.element?.debugDescription.prefix(120) ?? "-")")
            return false
        }
    }

    private func isNavigationTitle(_ element: XCUIElement) -> Bool {
        element.elementType == .staticText && app.navigationBars.staticTexts[element.label].exists
    }

    /// The WCAG contrast between the lightest and darkest pixels of a plain text element.
    private func measuredContrast(of element: XCUIElement) -> Double {
        guard let image = element.screenshot().image.cgImage else { return 1 }
        let (width, height) = (image.width, image.height)
        let pixels = drawnBytes(of: image, width: width, height: height, bytesPerPixel: 4,
                                space: CGColorSpace(name: CGColorSpace.sRGB)!, alpha: .noneSkipLast)
        func linear(_ value: UInt8) -> Double {
            let part = Double(value) / 255
            return part <= 0.04045 ? part / 12.92 : pow((part + 0.055) / 1.055, 2.4)
        }
        let luminance = stride(from: 0, to: pixels.count, by: 4).map {
            0.2126 * linear(pixels[$0]) + 0.7152 * linear(pixels[$0 + 1]) + 0.0722 * linear(pixels[$0 + 2])
        }
        guard let lightest = luminance.max(), let darkest = luminance.min() else { return 1 }
        print("CONTRAST \(element.label): \((lightest + 0.05) / (darkest + 0.05))")
        return (lightest + 0.05) / (darkest + 0.05)
    }

    /// The memory is only valid inside the closure, so the context is made and drawn there.
    private func drawnBytes(of image: CGImage, width: Int, height: Int, bytesPerPixel: Int,
                            space: CGColorSpace, alpha: CGImageAlphaInfo) -> [UInt8] {
        var bytes = [UInt8](repeating: 0, count: width * height * bytesPerPixel)
        let isDrawn = bytes.withUnsafeMutableBytes { memory in
            guard let context = CGContext(data: memory.baseAddress, width: width, height: height, bitsPerComponent: 8,
                                          bytesPerRow: width * bytesPerPixel, space: space, bitmapInfo: alpha.rawValue)
            else { return false }
            context.interpolationQuality = .medium
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        XCTAssertTrue(isDrawn, "The screenshot could not be drawn, so nothing was measured")
        return bytes
    }
}
