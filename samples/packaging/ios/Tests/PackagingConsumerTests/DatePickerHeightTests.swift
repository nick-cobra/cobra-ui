import PackagingSample
import UIKit
import XCTest

/// Opens the date picker in windows of different heights and looks for the last week of the month in the sheet.
@MainActor
final class DatePickerHeightTests: XCTestCase {
    private var page = UIViewController()

    func testEveryWeekIsInTheSheet() async throws { try await assertWeeks(.datesheet, above: ["Date"]) }

    func testEveryWeekIsInTheSheetBelowAClearAction() async throws { try await assertWeeks(.dateclearsheet, above: ["Date", "Clear"]) }

    /// On a phone the title takes two lines.
    func testEveryWeekIsInTheSheetBelowALongTitle() async throws {
        try await assertWeeks(.datelongtitlesheet, above: ["Last day to register for the season"])
    }

    /// The window becomes low and high again, as when a phone is unfolded and folded.
    private func assertWeeks(_ place: PickerGroundPlace, above texts: [String]) async throws {
        let window = try await mount(place)
        let sheet = try XCTUnwrap(page.presentedViewController)
        let picker = try XCTUnwrap(first(UIDatePicker.self, in: sheet.view))
        let full = window.frame
        try await settle(sheet.view)
        let above = try spaceAbove(picker, below: texts, in: sheet, window)
        var chosen: Date?
        var highAtFirst: CGFloat?
        for height in [full.height, 640, full.height] {
            window.frame.size.height = height
            let size = "\(place), window \(Int(full.width)) x \(Int(height))"
            try await settle(sheet.view)
            if let chosen {
                XCTAssertEqual(picker.date, chosen, "\(size): the chosen day is kept")
                try assertLastWeek(picker, in: sheet, window, "\(size), the day chosen before")
            }
            // 31 August is alone in a sixth week, and December has five.
            for month in [8, 12] {
                let date = try XCTUnwrap(Calendar.current.date(from: DateComponents(year: 2026, month: month, day: 31, hour: 12)))
                picker.setDate(date, animated: false)
                picker.sendActions(for: .valueChanged)
                chosen = date
                try await settle(sheet.view)
                try assertLastWeek(picker, in: sheet, window, "\(size), 31/\(month)")
            }
            // In the sheet's own points: an iPhone draws a sheet of half height a little smaller.
            XCTAssertEqual(picker.convert(picker.bounds, to: sheet.view).minY, above, accuracy: 1, "\(size): the texts keep their space")
            XCTAssertIdentical(page.presentedViewController, sheet, size)
            if height == full.height {
                let shown = sheet.view.convert(sheet.view.bounds, to: window).height
                XCTAssertEqual(shown, highAtFirst ?? shown, accuracy: 1, size)
                highAtFirst = shown
            }
        }
    }

    /// The space from the top of the sheet to the calendar, after a look at each text in it. They are one below the other.
    ///
    /// Compose does not tell the new place of a text when only the sheet moves, so this is for a window that has not changed.
    private func spaceAbove(_ picker: UIDatePicker, below texts: [String], in sheet: UIViewController, _ window: UIWindow) throws -> CGFloat {
        var end = sheet.view.convert(sheet.view.bounds, to: window).minY
        for text in texts {
            let element = try XCTUnwrap(elements(sheet.view).first { $0.accessibilityLabel == text }, "No \(text)")
            let frame = window.convert(element.accessibilityFrame, from: window.screen.coordinateSpace)
            XCTAssertGreaterThan(frame.height, 10, text)
            XCTAssertGreaterThanOrEqual(frame.minY, end, text)
            end = frame.maxY
        }
        XCTAssertGreaterThanOrEqual(picker.convert(picker.bounds, to: window).minY, end, "The calendar is below the texts")
        return picker.convert(picker.bounds, to: sheet.view).minY
    }

    /// The 31st is in the part of the sheet that the window shows.
    private func assertLastWeek(_ picker: UIDatePicker, in sheet: UIViewController, _ window: UIWindow, _ name: String) throws {
        let shown = sheet.view.convert(sheet.view.bounds, to: window).intersection(window.bounds)
        let days = lastDays(picker)
        XCTAssertEqual(days.count, 1, "\(name): the 31st")
        let last = picker.convert(try XCTUnwrap(days.first, "\(name): the last week is missing"), to: window)
        print("\(name): sheet \(shown), the 31st \(last)")
        XCTAssertLessThanOrEqual(last.maxY, shown.maxY, "\(name): the last week is in the sheet")
    }

    /// The whole cell of every "31" in the month on show, so with its circle. The months before and after it are beside the calendar.
    private func lastDays(_ picker: UIDatePicker) -> [CGRect] {
        labels(picker).filter { $0.text == "31" }.compactMap(cell).map { $0.convert($0.bounds, to: picker) }.filter { picker.bounds.minX...picker.bounds.maxX ~= $0.midX }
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
            let now = [view.superview?.layer.presentation()?.frame ?? view.frame] + lastDays(picker)
            still = now == last ? still + 1 : 0
            last = now
        }
    }

    private func first<View: UIView>(_ type: View.Type, in view: UIView) -> View? {
        view as? View ?? view.subviews.lazy.compactMap { self.first(type, in: $0) }.first
    }

    private func mount(_ place: PickerGroundPlace) async throws -> UIWindow {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        page = PickerGroundProbe(place: place, usesCobraTheme: false).createPage()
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
