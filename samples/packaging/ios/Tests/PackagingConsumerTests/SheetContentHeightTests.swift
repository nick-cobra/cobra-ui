import PackagingSample
import UIKit
import XCTest

/// Follows a sheet that is as high as its content, in every frame, with UIKit's own presentation.
@MainActor
final class SheetContentHeightTests: XCTestCase {
    private static let components = ["sheet", "steps"]
    private var page = ContentHeightPage(component: "sheet", content: "rows", large: false)
    private var screen = UIViewController()
    private var sheet: UIViewController? { screen.presentedViewController }

    func testASheetOpensAtTheHeightOfItsContentInOneMovement() async throws {
        for component in Self.components {
            try await mount(component)
            let frames = try await record("\(component) opens") { self.page.open = true }
            try assertHeight(component)
            XCTAssertEqual(frames.movements, 1, "\(component): \(frames)")
            XCTAssertEqual(frames.resizes, 0, "\(component) has another height first: \(frames)")
            XCTAssertLessThanOrEqual(frames.back, 1, "\(component) goes back: \(frames)")
        }
    }

    /// Shows that the test above notices a second height while the sheet is still opening.
    func testContentThatComesWhileTheSheetOpensIsASecondHeight() async throws {
        for component in Self.components {
            try await open(component)
            let first = try XCTUnwrap(sheet).view.bounds.height
            page.open = false
            try await eventually { self.sheet == nil }
            try await mount(component)
            var before = Frames()
            let frames = try await record("\(component) opens early", { self.page.open = true }, whileOpening: {
                before = $0
                self.page.rows += 2
            })
            try assertHeight(component)
            XCTAssertEqual(frames.resizes, 1, "\(component): \(frames)")
            XCTAssertEqual(frames.movements, 1, "\(component): \(frames)")
            XCTAssertTrue(frames.isResizedWhileOpening, "\(component) had opened already: \(frames)")
            XCTAssertEqual(try XCTUnwrap(before.all.first).given, first, accuracy: 0.5, "\(component): \(frames)")
            XCTAssertEqual(before.resizes, 0, "\(component) changes before the rows come: \(before)")
            // The sheet is drawn higher than the first content needs while it still opens, and not in one jump.
            let last = try XCTUnwrap(frames.all.last)
            let higher = frames.all.filter { $0.top < last.top + last.given - first - 1 }
            XCTAssertEqual(higher.first?.isOpening, true, "\(component) opens at the old height first: \(frames)")
            XCTAssertGreaterThanOrEqual(Set(higher.map { $0.top.rounded() }).count, 4, "\(component) jumps: \(frames)")
            XCTAssertLessThanOrEqual(frames.back, 1, "\(component) goes back: \(frames)")
        }
    }

    func testASheetFollowsItsContentInOneMovement() async throws {
        for component in Self.components {
            try await open(component)
            let window = try XCTUnwrap(screen.view.window)
            var changes: [(String, () -> Void)] = [
                ("a row more", { self.page.rows += 1 }),
                ("a row less", { self.page.rows -= 1 }),
            ]
            if #available(iOS 17, *) {
                changes += [
                    ("larger text", { window.traitOverrides.preferredContentSizeCategory = .accessibilityLarge }),
                    ("smaller text", { window.traitOverrides.preferredContentSizeCategory = .large }),
                ]
            }
            if component == "sheet" {
                changes += [("held, a row more", { self.page.rows += 1 }), ("held, a row less", { self.page.rows -= 1 })]
            }
            for (change, make) in changes {
                let name = "\(component), \(change)"
                let isHeld = change.hasPrefix("held")
                page.held = isHeld
                try await eventually { self.sheet?.isModalInPresentation == isHeld }
                let before = try XCTUnwrap(sheet).view.bounds.height
                let frames = try await record(name, make)
                XCTAssertNotEqual(try XCTUnwrap(sheet).view.bounds.height, before, name)
                try assertHeight(name)
                XCTAssertEqual(frames.movements, 1, "\(name): \(frames)")
                XCTAssertGreaterThanOrEqual(frames.between, 3, "\(name) jumps: \(frames)")
                XCTAssertLessThanOrEqual(frames.back, 1, "\(name) goes back: \(frames)")
                XCTAssertEqual(sheet?.isModalInPresentation, isHeld, name)
            }
        }
    }

    func testTheHeightChangesTogetherWithTheMoveToAnotherStep() async throws {
        try await open("steps")
        for (name, step, move) in [("forward", "Second", { self.page.next() }), ("back", "First", { self.page.back() })] {
            let frames = try await record(name, move)
            try assertHeight(name, step: step)
            XCTAssertEqual(frames.movements, 1, "\(name): \(frames)")
            let change = frames.changeInTransition
            XCTAssertLessThan(change.start, 0.5, "\(name) waits for the move: \(frames)")
            XCTAssertGreaterThan(change.doneAtTheEnd, 0.9, "\(name) goes on after the move: \(frames)")
            XCTAssertGreaterThanOrEqual(frames.between, 3, "\(name) jumps: \(frames)")
            XCTAssertLessThanOrEqual(frames.back, 1, "\(name) goes back: \(frames)")
        }
    }

    /// As after turning the device on the second step. The first step was last measured in the other window.
    func testAStepThatReturnsInAnotherWindowTakesItsHeightThereAtOnce() async throws {
        try await mount("steps")
        page.rows = 30
        page.open = true
        try await arrival()
        let large = try XCTUnwrap(sheet).view.bounds.height
        page.open = false
        try await eventually { self.sheet == nil }

        try await mount("steps")
        let window = try XCTUnwrap(screen.view.window)
        let whole = window.frame
        window.frame.size.height = 420
        page.rows = 30
        page.open = true
        try await arrival()
        XCTAssertLessThan(try XCTUnwrap(sheet).view.bounds.height, 420)
        page.next()
        try await arrival()
        window.frame = whole
        await rest()
        try assertHeight("second", step: "Second")
        let frames = try await record("back in another window") { self.page.back() }
        XCTAssertEqual(try XCTUnwrap(sheet).view.bounds.height, large, accuracy: 1)
        XCTAssertEqual(frames.resizes, 1, "\(frames)")
        XCTAssertEqual(frames.movements, 1, "\(frames)")
        XCTAssertLessThanOrEqual(frames.back, 1, "goes back: \(frames)")
        XCTAssertLessThan(frames.changeInTransition.start, 0.5, "waits for the move: \(frames)")
    }

    /// The first step was last measured before the change. It was lower than the second one then, and is higher now, so a
    /// sheet that starts toward the old height has to turn round.
    func testAStepThatReturnsTakesTheHeightItHasNow() async throws {
        let changes: [(String, Int32, (UIWindow) -> Void)] = [
            ("a narrower window", 5, { $0.frame.size.width -= 90 }),
            ("five rows more", 3, { _ in self.page.rows += 5 }),
        ]
        for (name, rows, change) in changes {
            try await mount("steps")
            page.rows = rows
            page.text = String(repeating: "The coach sends the plan. ", count: 8)
            page.open = true
            try await arrival()
            page.next()
            try await arrival()
            change(try XCTUnwrap(screen.view.window))
            await rest()
            try assertHeight(name, step: "Second")
            let frames = try await record("back after \(name)") { self.page.back() }
            try assertHeight(name)
            XCTAssertEqual(frames.resizes, 1, "\(name): \(frames)")
            XCTAssertEqual(frames.movements, 1, "\(name): \(frames)")
            XCTAssertLessThanOrEqual(frames.back, 1, "\(name) goes back: \(frames)")
            XCTAssertLessThan(frames.changeInTransition.start, 0.5, "\(name) waits for the move: \(frames)")
        }
    }

    func testTheGrabberFollowsTheParameterAndKeepsItsSpace() async throws {
        for component in Self.components {
            try await open(component)
            let presentation = try XCTUnwrap(sheet?.sheetPresentationController)
            let height = try XCTUnwrap(sheet).view.bounds.height
            XCTAssertTrue(presentation.prefersGrabberVisible, component)
            for shows in [false, true] {
                let recorder = FrameRecorder { [weak self] in self?.sheet }
                defer { recorder.stop() }
                try await eventually { !recorder.frames.all.isEmpty }
                page.showsGrabber = shows
                try await eventually { presentation.prefersGrabberVisible == shows && recorder.frames.restsFor(1.3) }
                XCTAssertFalse(recorder.frames.hasMoved, "\(component), grabber \(shows): \(recorder.frames)")
                XCTAssertEqual(recorder.frames.resizes, 0, "\(component), grabber \(shows): \(recorder.frames)")
                XCTAssertEqual(try XCTUnwrap(sheet).view.bounds.height, height, component)
                try assertHeight(component)
            }
        }
    }

    /// The guard, the hold, Close and the background do what they do in a large sheet.
    func testItClosesAndLooksAsALargeSheetDoes() async throws {
        for component in Self.components {
            var seen: [[String]] = []
            for large in [true, false] {
                try await mount(component, large: large)
                page.closeTitle = "Close"
                page.open = true
                try await arrival()
                let opaque = try note("opaque")
                page.glass = true
                try await eventually { self.sheet?.view.backgroundColor == .clear }
                try await arrival()
                let sheet = try XCTUnwrap(sheet)
                var notes = [opaque, try note("open")]
                page.guarded = true
                try await eventually { sheet.isModalInPresentation }
                notes.append(try note("guarded"))
                page.guarded = false
                try await eventually { !sheet.isModalInPresentation }
                notes.append(try note("free"))
                if component == "sheet" {
                    page.held = true
                    try await eventually { sheet.isModalInPresentation }
                    notes.append(try note("held"))
                    page.held = false
                    try await eventually { !sheet.isModalInPresentation }
                }
                UIButton(primaryAction: try XCTUnwrap(close?.primaryAction)).sendActions(for: .primaryActionTriggered)
                try await eventually { self.sheet == nil }
                notes.append("closed \(page.closed)")
                seen.append(notes)
            }
            XCTAssertEqual(seen[1], seen[0], component)
            XCTAssertEqual(seen[1].last, "closed 1", component)
            print("NOTES \(component): \(seen)")
            XCTAssertTrue(seen[1][0].hasSuffix("clear false, drawn with alpha 255"), "\(seen[1])")
            XCTAssertTrue(seen[1][1].hasSuffix("clear true, drawn with alpha 0"), "\(seen[1])")
            XCTAssertTrue(seen[1][1].contains("can close true") && seen[1][2].contains("can close false"), "\(seen[1])")
        }
    }

    private var close: UIBarButtonItem? {
        ((sheet as? UINavigationController)?.viewControllers.first)?.navigationItem.leftBarButtonItem
    }

    private func note(_ name: String) throws -> String {
        let sheet = try XCTUnwrap(sheet)
        let back = sheet.view.backgroundColor == .clear && !sheet.view.isOpaque
        return "\(name): can close \(close?.isEnabled ?? false), swipe refused \(sheet.isModalInPresentation), "
            + "clear \(back), drawn with alpha \(alphaBelowTheText(of: sheet.view))"
    }

    /// How opaque the sheet itself draws an empty place at its lower edge, from 0 to 255.
    private func alphaBelowTheText(of view: UIView) -> Int {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = false
        let place = CGRect(x: view.bounds.midX, y: view.bounds.maxY - view.safeAreaInsets.bottom - 6, width: 1, height: 1).integral
        let image = UIGraphicsImageRenderer(bounds: place, format: format).image { _ in
            view.drawHierarchy(in: view.bounds, afterScreenUpdates: true)
        }
        var pixel = [UInt8](repeating: 0, count: 4)
        CGContext(
            data: &pixel, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 4,
            space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )!.draw(image.cgImage!, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return Int(pixel[3])
    }

    /// The content with the space for the grabber, the bar and the safe area.
    private func assertHeight(_ name: String, step: String = "First", line: UInt = #line) throws {
        let sheet = try XCTUnwrap(sheet, line: line)
        let bar = (sheet as? UINavigationController)?.navigationBar.frame.maxY ?? 0
        let grabber: CGFloat = bar == 0 ? 20 : 0
        let content = page.contentHeight(step: step)
        XCTAssertGreaterThan(content, 100, name, line: line)
        let parts = content + grabber + bar + sheet.view.safeAreaInsets.bottom
        XCTAssertEqual(sheet.view.bounds.height, parts, accuracy: 1, "\(name): \(content) + \(grabber) + \(bar)", line: line)
    }

    private func open(_ component: String) async throws {
        try await mount(component)
        page.open = true
        try await arrival()
    }

    private func arrival() async throws {
        try await eventually { self.sheet.map { !$0.isBeingPresented && $0.viewIfLoaded?.window != nil } == true }
        await rest()
    }

    private func mount(_ component: String, large: Bool = false) async throws {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        let page = ContentHeightPage(component: component, content: "rows", large: large)
        let screen = page.createScreen()
        (self.page, self.screen) = (page, screen)
        window.rootViewController = screen
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor in
            page.open = false
            screen.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }
        try await eventually { screen.viewIfLoaded?.window != nil && screen.transitionCoordinator == nil }
    }

    /// Every frame from `change` until one second after the sheet has come to rest, which takes 0.3 seconds to tell.
    private func record(_ name: String, _ change: () -> Void, whileOpening: ((Frames) -> Void)? = nil) async throws -> Frames {
        let recorder = FrameRecorder { [weak self] in self?.sheet }
        defer { recorder.stop() }
        // Of an open sheet, its place before the change is the first frame.
        if sheet != nil { try await eventually { !recorder.frames.all.isEmpty } }
        change()
        if let whileOpening {
            try await eventually { recorder.frames.hasMoved }
            whileOpening(recorder.frames)
        }
        try await eventually { recorder.frames.hasMoved && recorder.frames.restsFor(1.3) }
        print("FRAMES \(name): \(recorder.frames)")
        return recorder.frames
    }

    private func rest() async { try? await Task.sleep(for: .milliseconds(700)) }

    private func eventually(file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool) async throws {
        let deadline = ContinuousClock.now + .seconds(10)
        while !predicate() {
            guard ContinuousClock.now < deadline else {
                XCTFail("Not within 10 seconds", file: file, line: line)
                throw CancellationError()
            }
            try await Task.sleep(for: .milliseconds(10))
        }
    }
}

/// Where the top edge of the sheet was drawn, and how high the sheet was drawn.
private struct Frames: CustomStringConvertible {
    struct Frame {
        var time: CFTimeInterval
        var top: CGFloat
        var height: CGFloat
        /// The height that UIKit has given the sheet, and that the drawn one moves to.
        var given: CGFloat
        var inTransition: Bool
        var isOpening: Bool
    }
    var all: [Frame] = []
    private static let step: CGFloat = 0.5
    private static let pause = 0.3

    /// The frames that are away from the last place by more than the step, so that a slow drift counts too.
    private func moves(by step: CGFloat = Self.step, _ value: (Frame) -> CGFloat) -> [Int] {
        guard var place = all.first.map(value) else { return [] }
        return all.indices.filter { index in
            guard abs(value(all[index]) - place) > step else { return false }
            place = value(all[index])
            return true
        }
    }
    private var moves: [Int] { moves { $0.top } }
    var hasMoved: Bool { !moves.isEmpty }
    /// Movements with a pause between them.
    var movements: Int {
        zip(moves, moves.dropFirst()).filter { all[$1 - 1].time - all[$0].time >= Self.pause }.count + (moves.isEmpty ? 0 : 1)
    }
    /// How often UIKit gave the sheet another height. One point is the accuracy of every height here.
    var resizes: Int { moves(by: 1) { $0.given }.count }
    var isResizedWhileOpening: Bool { moves(by: 1) { $0.given }.first.map { all[$0].isOpening } ?? false }
    /// When the drawn height starts to change, as a part of UIKit's move to another step, and how much is done at its end.
    var changeInTransition: (start: Double, doneAtTheEnd: CGFloat) {
        guard let first = all.firstIndex(where: \.inTransition), let last = all.lastIndex(where: \.inTransition), let rest = all.last,
              let start = moves({ $0.height }).first, last > first, rest.height != all[first].height else { return (1, 0) }
        let done = (all[last].height - all[first].height) / (rest.height - all[first].height)
        // A busy computer can stop between two frames. Such a stop counts as a tenth of a second.
        func time(to end: Int) -> Double { (first..<max(first, end)).map { min(all[$0 + 1].time - all[$0].time, 0.1) }.reduce(0, +) }
        return (time(to: start) / time(to: last), done)
    }
    /// Different positions between the first and the last.
    var between: Int {
        guard let first = all.first?.top, let last = all.last?.top else { return 0 }
        let inside = (min(first, last) + Self.step)..<max(max(first, last) - Self.step, min(first, last) + Self.step)
        return Set(all.map { ($0.top * 2).rounded() / 2 }.filter(inside.contains)).count
    }
    /// The furthest that the edge goes against its direction.
    var back: CGFloat {
        guard let first = all.first?.top, let last = all.last?.top else { return 0 }
        var reached = first, back: CGFloat = 0
        for frame in all {
            let ahead = last > first ? frame.top - reached : reached - frame.top
            if ahead > 0 { reached = frame.top } else { back = max(back, -ahead) }
        }
        return back
    }
    func restsFor(_ seconds: CFTimeInterval) -> Bool {
        guard let end = all.last?.time else { return false }
        return end - (moves.last.map { all[$0].time } ?? all[0].time) >= seconds
    }
    var description: String {
        let places = all.map { frame in
            let places = [frame.top, frame.height, frame.given].map { "\(($0 * 10).rounded() / 10)" }.joined(separator: " ")
            return "\(Int((frame.time - all[0].time) * 1000)) ms \(places)\(frame.inTransition ? "*" : "")"
        }
        return "\(movements) movements, \(places.joined(separator: ", "))"
    }
}

@MainActor
private final class FrameRecorder: NSObject {
    private(set) var frames = Frames()
    private let sheet: () -> UIViewController?
    private var link: CADisplayLink?
    private var wasLost = false
    private var isLostNow = false

    init(sheet: @escaping () -> UIViewController?) {
        self.sheet = sheet
        super.init()
        link = CADisplayLink(target: self, selector: #selector(tick))
        link?.add(to: .main, forMode: .common)
    }

    func stop() { link?.invalidate() }

    /// A layer without an animation is where it has been put, and a jump is seen there too.
    private func shown(_ layer: CALayer) -> CALayer {
        guard layer.animationKeys()?.isEmpty == false, let drawn = layer.presentation() else { return layer }
        return isLost(layer, drawn) ? layer : drawn
    }

    /// On an open iPhone Duo, UIKit tells 0, 0 as the drawn place of the sheet for one frame as a move ends. A recording
    /// of the screen does not show it. Two such frames, or one on another device, count as a jump.
    private func isLost(_ layer: CALayer, _ drawn: CALayer) -> Bool {
        guard !wasLost, let view = layer.delegate as? UIView, let window = view.window,
              view.traitCollection.userInterfaceIdiom == .phone, min(window.bounds.width, window.bounds.height) > 500,
              abs(drawn.frame.minX) + abs(drawn.frame.minY) < 0.01, layer.frame.minX > 1, layer.frame.minY > 1 else { return false }
        isLostNow = true
        return true
    }

    @objc private func tick() {
        guard let sheet = sheet(), let view = sheet.viewIfLoaded, let window = view.window else { return }
        wasLost = isLostNow
        isLostNow = false
        var place = shown(view.layer).bounds
        for layer in sequence(first: view.layer, next: { $0.superlayer }).prefix(while: { $0 !== window.layer }).map(shown) {
            let anchor = CGPoint(
                x: layer.bounds.minX + layer.anchorPoint.x * layer.bounds.width, y: layer.bounds.minY + layer.anchorPoint.y * layer.bounds.height
            )
            place = place.offsetBy(dx: -anchor.x, dy: -anchor.y).applying(layer.affineTransform()).offsetBy(dx: layer.position.x, dy: layer.position.y)
        }
        let moving = (sheet as? UINavigationController)?.topViewController?.transitionCoordinator != nil
        frames.all.append(.init(
            time: CACurrentMediaTime(), top: place.minY, height: place.height, given: view.bounds.height,
            inTransition: moving, isOpening: sheet.isBeingPresented
        ))
    }
}
