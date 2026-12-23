import PackagingSample
import UIKit
import XCTest

/// Changes a page's theme behind a real alert and a real sheet. UIKit dims the page's tint there, and the accent is that tint.
@MainActor
final class AccentTests: XCTestCase {
    private var probe = AccentProbe()
    private var page = UIViewController()

    func testTheAccentIsGreyBehindAnAlertAndHasItsColourAfterwards() async throws {
        let dark = try await mountAndRecordTheDarkAccent()
        probe.alert = true
        try await eventually { self.page.presentedViewController is UIAlertController && self.isPresentationAtRest }
        try await assertGreyWhenTheThemeChanges("While the alert is open")

        probe.alert = false
        try await eventually { self.page.presentedViewController == nil }
        XCTAssertNotEqual(page.view.tintAdjustmentMode, .dimmed)
        try await assertAccentStays(dark, "After the alert closed")
    }

    func testTheAccentIsGreyBehindASheetAndHasItsColourAfterwards() async throws {
        let dark = try await mountAndRecordTheDarkAccent()
        probe.sheet = true
        try await eventually { self.page.presentedViewController != nil && self.isPresentationAtRest }
        try await assertGreyWhenTheThemeChanges("While the sheet is open")

        probe.sheet = false
        try await eventually { self.page.presentedViewController == nil }
        XCTAssertNotEqual(page.view.tintAdjustmentMode, .dimmed)
        try await assertAccentStays(dark, "After the sheet closed")
    }

    func testAnAppsOwnAccentStaysBehindAnAlertAndASheet() async throws {
        _ = try await mountAndRecordTheDarkAccent()
        probe.ownAccent = true
        let accent = "ff0052cc"
        try await eventually { self.probe.shownAccent == accent }
        for (name, over) in [("alert", \AccentProbe.alert), ("sheet", \AccentProbe.sheet)] {
            probe[keyPath: over] = true
            try await eventually { self.page.presentedViewController != nil && self.isPresentationAtRest }
            XCTAssertEqual(page.view.tintAdjustmentMode, .dimmed, name)
            try await assertAccentStays(accent, "Behind the \(name)")
            probe.dark = true
            try await eventually { self.probe.shownDark }
            try await assertAccentStays(accent, "Dark behind the \(name)")

            probe[keyPath: over] = false
            try await eventually { self.page.presentedViewController == nil }
            try await assertAccentStays(accent, "After the \(name) closed")
            probe.dark = false
            try await eventually { !self.probe.shownDark }
        }
    }

    /// Changes the theme to dark. The accent is the page's own tint, which UIKit has dimmed.
    private func assertGreyWhenTheThemeChanges(
        _ message: String, file: StaticString = #filePath, line: UInt = #line
    ) async throws {
        XCTAssertEqual(page.view.tintAdjustmentMode, .dimmed, message, file: file, line: line)
        probe.dark = true
        try await eventually { self.probe.shownDark }
        try await assertAccentStays(pageTint, message, file: file, line: line)
    }

    /// The page's own tint colour as ARGB, like the probe's accent.
    private var pageTint: String {
        var (red, green, blue, alpha) = (CGFloat(), CGFloat(), CGFloat(), CGFloat())
        page.view.tintColor.resolvedColor(with: page.traitCollection)
            .getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        return [alpha, red, green, blue].map { String(format: "%02x", Int(($0 * 255).rounded())) }.joined()
    }

    /// Leaves the page light.
    private func mountAndRecordTheDarkAccent() async throws -> String {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        let probe = AccentProbe()
        let page = probe.createPage()
        (self.probe, self.page) = (probe, page)
        window.rootViewController = page
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor in
            page.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }
        probe.dark = true
        try await eventually { probe.shownDark }
        let dark = probe.shownAccent
        probe.dark = false
        try await eventually { !probe.shownDark }
        XCTAssertNotEqual(probe.shownAccent, dark)
        return dark
    }

    private var isPresentationAtRest: Bool {
        guard let presented = page.presentedViewController else { return false }
        return !presented.isBeingPresented && presented.viewIfLoaded?.window != nil
    }

    private func assertAccentStays(
        _ accent: String, _ message: String, file: StaticString = #filePath, line: UInt = #line
    ) async throws {
        var seen = Set<String>()
        for _ in 0..<25 {
            seen.insert(probe.shownAccent)
            try await Task.sleep(for: .milliseconds(20))
        }
        XCTAssertEqual(seen, [accent], message, file: file, line: line)
    }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = ContinuousClock.now + .seconds(8)
        while !predicate() {
            guard ContinuousClock.now < deadline else {
                XCTFail("Accent \(probe.shownAccent), dark \(probe.shownDark)", file: file, line: line)
                throw CancellationError()
            }
            try await Task.sleep(for: .milliseconds(10))
        }
    }
}
