import PackagingSample
import UIKit
import XCTest

/// Opens the date picker in windows of different heights and looks for the last week of the month in the sheet.
@MainActor
final class DatePickerHeightTests: XCTestCase {
    private var page = UIViewController()

    func testEveryWeekIsInTheSheet() async throws { try await assertWeeks(.datesheet, above: ["Date"]) }

    func testEveryWeekIsInTheSheetBelowAClearAction() async throws { try await assertWeeks(.dateclearsheet, above: ["Date", "Clear"]) }

    func testEveryWeekIsInTheSheetBelowATitleOfTwoLines() async throws {
        let title = "Last day to register for the season"
        try await assertWeeks(.datelongtitlesheet, above: [title])
        // An unfolded phone and an iPad have room for it in one line.
        if page.view.bounds.width < 500 { XCTAssertGreaterThan(try frame(of: title, page.view.window).height, 50, "Two lines") }
    }

    /// A phone that loses its safe area at the bottom has less room at half height, with the same size of the window.
    func testTheHeightFollowsTheSafeAreaAlone() async throws {
        let window = try await mount(UIScreen.main.bounds.width < 440 ? .dateclearsheet : .datesheet)
        try XCTSkipIf(window.bounds.width > 500, "Half height is too low there with a safe area too")
        let sheet = try XCTUnwrap(page.presentedViewController)
        try await settle(sheet.view)
        let opened = sheet.view.bounds.height
        window.lostBottom = window.safeAreaInsets.bottom
        page.additionalSafeAreaInsets.bottom = -window.lostBottom
        try await settle(sheet.view)
        XCTAssertGreaterThan(sheet.view.bounds.height, opened + 20)
        XCTAssertIdentical(page.presentedViewController, sheet)
        window.lostBottom = 0
        page.additionalSafeAreaInsets.bottom = 0
        try await settle(sheet.view)
        XCTAssertEqual(sheet.view.bounds.height, opened, accuracy: 1)
    }

    /// In 2026 August has days in six weeks and December in five, with Sunday and with Monday as the first day.
    private func assertWeeks(_ place: PickerGroundPlace, above texts: [String]) async throws {
        for (month, weeks) in [(8, 6), (12, 5)] {
            let window = try await mount(place, month: month)
            let sheet = try XCTUnwrap(page.presentedViewController)
            let picker = try XCTUnwrap(first(UIDatePicker.self, in: sheet.view))
            let full = window.frame.height
            let name = "\(place), month \(month), window \(Int(window.frame.width))"
            try await settle(sheet.view)
            let opened = sheet.view.convert(sheet.view.bounds, to: window)
            print("\(name) x \(Int(full)): opens at \(opened)")
            let places = try texts.map { sheet.view.convert(try frame(of: $0, window), from: window) }
            let drawn = places.map { pixels(of: $0, in: sheet.view) }
            for (text, pixels) in zip(texts, drawn) { XCTAssertGreaterThan(pixels.max()! - pixels.min()!, 80, "\(name): \(text) is drawn") }
            try assertVisible(places, weeks, in: sheet, window, "\(name) x \(Int(full)), opened")

            let chosen = try XCTUnwrap(Calendar.current.date(from: DateComponents(year: 2026, month: month, day: 31, hour: 12)))
            picker.setDate(chosen, animated: false)
            picker.sendActions(for: .valueChanged)
            // Low and high again, as when a phone is unfolded and folded.
            for height in [640, full] {
                window.frame.size.height = height
                try await settle(sheet.view)
                try assertVisible(places, weeks, in: sheet, window, "\(name) x \(Int(height))")
                // Compose does not tell the new place of a text when only the sheet moves, so look at what is drawn there.
                for (index, place) in places.enumerated() {
                    let difference = zip(pixels(of: place, in: sheet.view), drawn[index]).map { abs($0 - $1) }.max()!
                    XCTAssertLessThan(difference, 40, "\(name) x \(Int(height)): \(texts[index]) is drawn as before")
                }
                let visible = try XCTUnwrap(first(UIDatePicker.self, in: sheet.view))
                XCTAssertEqual(visible.date, chosen, "\(name) x \(Int(height)): the chosen day is kept")
                XCTAssertIdentical(page.presentedViewController, sheet, name)
            }
            XCTAssertEqual(sheet.view.convert(sheet.view.bounds, to: window).height, opened.height, accuracy: 1, name)
        }
    }

    /// The texts, at `places` in the sheet, and then every week are one below the other in the part of it that the window shows.
    private func assertVisible(_ places: [CGRect], _ weeks: Int, in sheet: UIViewController, _ window: UIWindow, _ name: String) throws {
        let shown = sheet.view.convert(sheet.view.bounds, to: window).intersection(window.bounds)
        let picker = try XCTUnwrap(first(UIDatePicker.self, in: sheet.view))
        var end = shown.minY
        for place in places {
            let frame = sheet.view.convert(place, to: window)
            XCTAssertGreaterThan(frame.height, 10, "\(name): a text")
            XCTAssertGreaterThanOrEqual(frame.minY, end, "\(name): a text")
            end = frame.maxY
        }
        let calendar = picker.convert(picker.bounds, to: window)
        XCTAssertGreaterThanOrEqual(calendar.minY, end, "\(name): the calendar is below the texts")
        let days = days(picker).mapValues { picker.convert($0, to: window) }
        XCTAssertEqual(days.count, 31, "\(name): days")
        let middles = days.values.map(\.midY).sorted()
        XCTAssertEqual(zip(middles, middles.dropFirst()).filter { $1 - $0 > 10 }.count + 1, weeks, "\(name): weeks")
        let last = try XCTUnwrap(days[31], "\(name): the last week is missing")
        print("\(name): sheet \(shown), texts end at \(end), calendar from \(calendar.minY), last week ends at \(last.maxY)")
        XCTAssertLessThanOrEqual(last.maxY, shown.maxY, "\(name): the last week is in the sheet")
    }

    /// Where the window shows a text of the sheet that has just opened.
    private func frame(of text: String, _ window: UIWindow?) throws -> CGRect {
        let window = try XCTUnwrap(window)
        let sheet = try XCTUnwrap(page.presentedViewController?.view)
        let element = try XCTUnwrap(elements(sheet).first { $0.accessibilityLabel == text }, "No \(text)")
        return window.convert(element.accessibilityFrame, from: window.screen.coordinateSpace)
    }

    /// The brightness of a part of the sheet, one value for each point.
    private func pixels(of place: CGRect, in sheet: UIView) -> [Int] {
        let place = place.integral
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.preferredRange = .standard
        let image = UIGraphicsImageRenderer(bounds: place, format: format).image { _ in
            sheet.drawHierarchy(in: sheet.bounds, afterScreenUpdates: true)
        }
        let width = Int(place.width), height = Int(place.height)
        var values = [UInt8](repeating: 0, count: width * height)
        values.withUnsafeMutableBytes { bytes in
            CGContext(
                data: bytes.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width,
                space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
            )!.draw(image.cgImage!, in: CGRect(x: 0, y: 0, width: width, height: height))
        }
        return values.map(Int.init)
    }

    /// The whole cell of every day in the month on show, so with its circle. The months before and after it are
    /// beside it, and on an iPad within the picker, which is wider than its calendar.
    private func days(_ picker: UIDatePicker) -> [Int: CGRect] {
        guard let calendar = first(UICollectionView.self, in: picker) else { return [:] }
        var days: [Int: CGRect] = [:]
        for label in labels(picker) {
            guard let day = label.text.flatMap({ Int($0) }), let cell = cell(of: label) else { continue }
            let middle = cell.convert(cell.bounds, to: calendar).midX
            if calendar.bounds.minX...calendar.bounds.maxX ~= middle { days[day] = cell.convert(cell.bounds, to: picker) }
        }
        return days
    }

    private func cell(of view: UIView) -> UICollectionViewCell? { view as? UICollectionViewCell ?? view.superview.flatMap(cell) }

    /// Without hidden views: a calendar keeps the cells of other months for later use.
    private func labels(_ view: UIView) -> [UILabel] {
        if view.isHidden || view.alpha == 0 { return [] }
        return (view as? UILabel).map { [$0] } ?? view.subviews.flatMap(labels)
    }

    private func elements(_ root: NSObject) -> [NSObject] {
        if root.isAccessibilityElement { return [root] }
        if let children = root.accessibilityElements as? [NSObject] { return children.flatMap(elements) }
        return (root as? UIView)?.subviews.flatMap(elements) ?? []
    }

    /// Waits until the drawn sheet and the days of its calendar have not moved for 0.3 seconds.
    private func settle(_ view: UIView) async throws {
        let picker = try XCTUnwrap(first(UIDatePicker.self, in: view))
        var last: [CGRect] = []
        var still = 0
        let deadline = ContinuousClock.now + .seconds(5)
        while still < 6 {
            guard ContinuousClock.now < deadline else { XCTFail("The sheet keeps moving"); throw CancellationError() }
            try await Task.sleep(for: .milliseconds(50))
            let now = [view.superview?.layer.presentation()?.frame ?? view.frame] + days(picker).sorted { $0.key < $1.key }.map(\.value)
            still = now == last ? still + 1 : 0
            last = now
        }
    }

    private func first<View: UIView>(_ type: View.Type, in view: UIView) -> View? {
        view as? View ?? view.subviews.lazy.compactMap { self.first(type, in: $0) }.first
    }

    private func mount(_ place: PickerGroundPlace, month: Int = 8, day: Int = 14) async throws -> SafeAreaWindow {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = SafeAreaWindow(windowScene: try XCTUnwrap(scenes.first))
        let probe = PickerGroundProbe(place: place, usesCobraTheme: false)
        probe.month = Int32(month)
        probe.day = Int32(day)
        page = probe.createPage()
        window.rootViewController = page
        window.makeKeyAndVisible()
        let page = page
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
        return window
    }
}

/// A window that can lose its safe area at the bottom.
private final class SafeAreaWindow: UIWindow {
    var lostBottom: CGFloat = 0
    override var safeAreaInsets: UIEdgeInsets {
        var insets = super.safeAreaInsets
        insets.bottom -= lostBottom
        return insets
    }
}
