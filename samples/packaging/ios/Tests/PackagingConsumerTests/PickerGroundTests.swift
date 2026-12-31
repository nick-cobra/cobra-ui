import PackagingSample
import UIKit
import XCTest

/// Compares the ground of a UIKit view, or of the bar, in a sheet with the sheet's own colour beside it, as the window shows them.
@MainActor
final class PickerGroundTests: XCTestCase {
    private var page = UIViewController()

    func testTheCalendarHasTheColourOfItsSheet() async throws { try await assertGround(.datesheet) }

    func testTheWheelsHaveTheColourOfTheirSheet() async throws { try await assertGround(.timesheet) }

    func testTheCalendarInAStepHasTheColourOfTheStep() async throws { try await assertGround(.datestep) }

    func testTheWheelsInAStepHaveTheColourOfTheStep() async throws { try await assertGround(.timestep) }

    func testAnAppsOwnViewHasTheColourOfItsSheet() async throws { try await assertGround(.ownview) }

    func testTheBarWithCloseHasTheColourOfItsSheet() async throws { try await assertGround(.closesheet, inBar: true) }

    func testTheBarOfAStepHasTheColourOfTheStep() async throws { try await assertGround(.datestep, inBar: true) }

    /// When the phone is turned or folded, the height changes its size class and the theme stays. Compose then does not draw the sheet anew.
    func testTheGroundStaysWhenTheSizeClassOfTheHeightChanges() async throws {
        guard #available(iOS 17.0, *) else { throw XCTSkip("Needs traitOverrides") }
        for place in [PickerGroundPlace.datesheet, .timesheet, .datestep, .timestep, .ownview] {
            let probe = try await mount(place, usesCobraTheme: false)
            let window = try XCTUnwrap(page.view.window)
            let sheet = try XCTUnwrap(page.presentedViewController)
            let shown = picker(in: sheet.view)
            let before = sheet.traitCollection.verticalSizeClass
            let other: UIUserInterfaceSizeClass = before == .regular ? .compact : .regular
            var seen: [UIUserInterfaceStyle: [Int]] = [:]
            // The theme changes while the height has its other size class, and the first size class returns under the new theme.
            for (sizeClass, style) in [(before, UIUserInterfaceStyle.light), (other, .light), (other, .dark), (before, .dark), (before, .light)] {
                window.traitOverrides.verticalSizeClass = sizeClass
                try setSystem(style)
                let name = "\(place), \(sizeClass == .compact ? "low" : "high"), \(style == .dark ? "dark" : "light")"
                try await waitForHeight(sizeClass, in: sheet, name)
                let colour = try await ground(of: place, inBar: false, probe, name)
                XCTAssertEqual(colour, seen[style] ?? colour, name)
                seen[style] = colour
                XCTAssertIdentical(page.presentedViewController, sheet, "\(name): the same sheet is open")
                XCTAssertIdentical(picker(in: sheet.view), shown, "\(name): with the same picker")
            }
            XCTAssertNotEqual(seen[.light], seen[.dark], "The theme has changed")
            page.dismiss(animated: false)
        }
    }

    func testASheetOfSystemMaterialKeepsItsClearView() async throws {
        for place in [PickerGroundPlace.materialsheet, .materialclosesheet] {
            _ = try await mount(place, usesCobraTheme: true)
            for style in [UIUserInterfaceStyle.dark, .light] {
                try setSystem(style)
                try await Task.sleep(for: .milliseconds(500))
                let sheet = try XCTUnwrap(page.presentedViewController)
                XCTAssertEqual(sheet is UINavigationController, place == .materialclosesheet)
                XCTAssertEqual(sheet.view.backgroundColor, .clear)
                XCTAssertFalse(sheet.view.isOpaque)
            }
            page.dismiss(animated: false)
        }
    }

    private func assertGround(
        _ place: PickerGroundPlace, inBar: Bool = false, file: StaticString = #filePath, line: UInt = #line
    ) async throws {
        for usesCobraTheme in [true, false] {
            let probe = try await mount(place, usesCobraTheme: usesCobraTheme)
            var seen: [[Int]] = []
            for style in [UIUserInterfaceStyle.dark, .light, .dark] {
                try setSystem(style)
                let name = "\(place)\(inBar ? " bar" : ""), \(usesCobraTheme ? "CobraTheme" : "Material"), \(style == .dark ? "dark" : "light")"
                seen.append(try await ground(of: place, inBar: inBar, probe, name, file: file, line: line))
            }
            XCTAssertNotEqual(seen[0], seen[1], "The theme has changed", file: file, line: line)
            XCTAssertEqual(seen[0], seen[2], file: file, line: line)
            page.dismiss(animated: false)
        }
    }

    /// Waits until the view's four corners, or three points of the bar, have the colour beside it, and gives that colour. Goes on after a failure, so that each case is seen.
    private func ground(
        of place: PickerGroundPlace, inBar: Bool, _ probe: PickerGroundProbe, _ name: String,
        file: StaticString = #filePath, line: UInt = #line
    ) async throws -> [Int] {
        let deadline = ContinuousClock.now + .seconds(5)
        var found = "no view"
        var stable = 0
        var last: UIImage?
        var around: [Int] = []
        while ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(100))
            guard let sheet = page.presentedViewController, !sheet.isBeingPresented, let window = page.view.window else { continue }
            let bar = (sheet as? UINavigationController)?.navigationBar
            let content = place == .ownview ? probe.ownView : picker(in: sheet.view)
            guard let view = inBar ? bar : content, view.window != nil else { continue }
            let frame = view.convert(view.bounds, to: window)
            let inside = frame.insetBy(dx: 3, dy: 3)
            // The bar has Close on the left, a title in the middle and the round corner of the sheet at the top right.
            let points = inBar
                ? [CGPoint(x: frame.maxX - 60, y: inside.minY), CGPoint(x: frame.maxX - 24, y: frame.midY), CGPoint(x: frame.maxX - 24, y: inside.maxY)]
                : [inside.minX, inside.maxX - 1].flatMap { x in [inside.minY, inside.maxY - 1].map { CGPoint(x: x, y: $0) } }
            let image = image(of: window)
            around = colour(at: inBar ? CGPoint(x: inside.minX, y: frame.maxY + 60) : CGPoint(x: frame.minX - 8, y: inside.minY), in: image)
            let grounds = points.map { colour(at: $0, in: image) }
            last = image
            found = "ground \(grounds), sheet \(around)"
            let isDark = around.reduce(0, +) < 384
            let agrees = isDark == (window.overrideUserInterfaceStyle == .dark)
                && grounds.allSatisfy { zip($0, around).allSatisfy { abs($0 - $1) <= 1 } }
            stable = agrees ? stable + 1 : 0
            if stable == 2 {
                print("\(name): \(found)")
                attach(image, name)
                return around
            }
        }
        if let last { attach(last, name) }
        XCTFail("\(name): \(found)", file: file, line: line)
        return around
    }

    private func waitForHeight(_ sizeClass: UIUserInterfaceSizeClass, in sheet: UIViewController, _ name: String) async throws {
        let deadline = ContinuousClock.now + .seconds(5)
        while sheet.view.traitCollection.verticalSizeClass != sizeClass {
            guard ContinuousClock.now < deadline else { XCTFail("\(name): the sheet has not got the size class"); throw CancellationError() }
            try await Task.sleep(for: .milliseconds(20))
        }
    }

    private func attach(_ image: UIImage, _ name: String) {
        let attachment = XCTAttachment(image: image)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func picker(in view: UIView) -> UIDatePicker? {
        view as? UIDatePicker ?? view.subviews.lazy.compactMap { self.picker(in: $0) }.first
    }

    private func image(of window: UIWindow) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.preferredRange = .standard
        return UIGraphicsImageRenderer(bounds: window.bounds, format: format).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
    }

    private func colour(at point: CGPoint, in image: UIImage) -> [Int] {
        var pixel = [UInt8](repeating: 0, count: 4)
        pixel.withUnsafeMutableBytes { bytes in
            let context = CGContext(
                data: bytes.baseAddress, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            )!
            context.interpolationQuality = .none
            let source = image.cgImage!
            context.draw(source, in: CGRect(
                x: -(point.x * image.scale).rounded(), y: (point.y * image.scale).rounded() + 1 - CGFloat(source.height),
                width: CGFloat(source.width), height: CGFloat(source.height)
            ))
        }
        return pixel[0..<3].map(Int.init)
    }

    /// Changes the window's traits, as the system does when it goes dark.
    private func setSystem(_ style: UIUserInterfaceStyle) throws {
        try XCTUnwrap(page.view.window).overrideUserInterfaceStyle = style
    }

    private func mount(_ place: PickerGroundPlace, usesCobraTheme: Bool) async throws -> PickerGroundProbe {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        let probe = PickerGroundProbe(place: place, usesCobraTheme: usesCobraTheme)
        let page = probe.createPage()
        self.page = page
        window.rootViewController = page
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor in
            page.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }
        let deadline = ContinuousClock.now + .seconds(10)
        while page.presentedViewController?.isBeingPresented != false {
            guard ContinuousClock.now < deadline else { XCTFail("No sheet"); throw CancellationError() }
            try await Task.sleep(for: .milliseconds(20))
        }
        return probe
    }
}
