import PackagingSample
import UIKit
import XCTest
@testable import PackagingApp

/// Closes an alert or a sheet that has an alert over it, and reads what UIKit then presents.
@MainActor
final class StackedDismissalTests: XCTestCase {
    private var probe = StackedDismissalProbe()
    private var root = UIViewController()
    /// Every controller seen since `mount`. Keeping them stops UIKit from reusing an address.
    private var seen: [UIViewController] = []

    func testClosingTheLowerAlertPresentsTheUpperOneAgainOnce() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        let first = try XCTUnwrap(presented.last)
        probe.open.remove("Lower")
        try await settles(["Upper"])
        XCTAssertFalse(presented.last === first)
        XCTAssertEqual(seen.map(name), ["Lower", "Upper", "Upper"])
        XCTAssertEqual(probe.received, [])

        probe.open.remove("Upper")
        try await settles([])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheLowerAlertOfAnotherScreenPresentsTheUpperOneAgainOnce() async throws {
        try await mount(["Lower"], ["Upper"])
        try await openInTurn("Lower", "Upper")
        probe.open.remove("Lower")
        try await settles(["Upper"])
        XCTAssertEqual(seen.map(name), ["Lower", "Upper", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheUpperAlertLeavesTheLowerOneWhereItIs() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        probe.open.remove("Upper")
        try await settles(["Lower"])
        XCTAssertEqual(seen.map(name), ["Lower", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingBothAlertsLeavesNone() async throws {
        // Compose lets go of the last one composed first.
        for screens in [[["Lower", "Upper"]], [["Upper", "Lower"]], [["Lower"], ["Upper"]], [["Upper"], ["Lower"]]] {
            try await mount(screens)
            try await openInTurn("Lower", "Upper")
            probe.open = []
            try await settles([])
            XCTAssertEqual(seen.map(name), ["Lower", "Upper"], "\(screens)")
            XCTAssertEqual(probe.received, [])
        }
    }

    func testClosingTheLowerAlertWhileTheUpperOneIsAppearingKeepsTheUpperOne() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower")
        probe.open.insert("Upper")
        try await eventually { self.presented.last.map { self.name($0) == "Upper" && $0.isBeingPresented } == true }
        probe.open.remove("Lower")
        try await settles(["Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheLowerAlertWhileTheUpperOneIsLeavingLeavesNone() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        probe.open.remove("Upper")
        try await eventually { self.presented.last.map { self.name($0) == "Upper" && $0.isBeingDismissed } == true }
        probe.open.remove("Lower")
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Lower", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testChangingTheLowerAlertKeepsBoth() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        probe.lowerTitle = "Lower changed"
        try await settles(["Lower changed", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetWithItsAlertLeavesNeither() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet", "Inside")
        probe.open = []
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Sheet", "Inside"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetWhileItsAlertIsAppearingLeavesNeither() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet")
        probe.open.insert("Inside")
        try await eventually { self.presented.last.map { self.name($0) == "Inside" && $0.isBeingPresented } == true }
        probe.open = []
        try await settles([])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetWhileItsAlertIsLeavingLeavesNeither() async throws {
        for sheet in ["Sheet", "Steps"] {
            try await mount([sheet])
            try await openInTurn(sheet, "Inside")
            probe.open.remove("Inside")
            try await eventually { self.presented.last.map { self.name($0) == "Inside" && $0.isBeingDismissed } == true }
            probe.open = []
            try await settles([])
            XCTAssertEqual(seen.map(name), [sheet, "Inside"])
            XCTAssertEqual(probe.received, sheet == "Steps" ? ["dismissed Steps"] : [])
        }
    }

    func testRemovingASheetDoesNotPresentAnAlertInsideItAgain() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet", "Inside")
        probe.open.remove("Sheet")
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Sheet", "Inside"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingOnlyTheAlertLeavesItsSheet() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet", "Inside")
        probe.open.remove("Inside")
        try await settles(["Sheet"])
        XCTAssertEqual(seen.map(name), ["Sheet", "Inside"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetPresentsAnAlertOfTheScreenBelowAgainOnce() async throws {
        try await mount(["Sheet", "Upper"])
        try await openInTurn("Sheet", "Upper")
        probe.open.remove("Sheet")
        try await settles(["Upper"])
        XCTAssertEqual(seen.map(name), ["Sheet", "Upper", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testDismissingAStepSheetPresentsAnAlertOfTheScreenBelowAgainOnce() async throws {
        try await mount(["Steps", "Upper"])
        try await openInTurn("Steps", "Upper")
        probe.open.remove("Steps")
        try await settles(["Upper"])
        XCTAssertEqual(seen.map(name), ["Steps", "Upper", "Upper"])
        XCTAssertEqual(probe.received, ["dismissed Steps"])
    }

    func testDismissingAStepSheetWithItsAlertLeavesNeither() async throws {
        try await mount(["Steps"])
        try await openInTurn("Steps", "Inside")
        probe.open = []
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Steps", "Inside"])
        XCTAssertEqual(probe.received, ["dismissed Steps"])
    }

    private var presented: [UIViewController] {
        Array(sequence(first: root, next: \.presentedViewController).dropFirst())
    }

    private func name(_ controller: UIViewController) -> String {
        (controller as? UIAlertController)?.title ?? (controller is UINavigationController ? "Steps" : "Sheet")
    }

    private func mount(_ screens: [String]...) async throws { try await mount(screens) }

    /// Each of `screens` is a Compose controller of its own, all in one window.
    private func mount(_ screens: [[String]]) async throws {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        let probe = StackedDismissalProbe()
        let root = UIViewController()
        (self.probe, self.root, seen) = (probe, root, [])
        window.rootViewController = root
        window.makeKeyAndVisible()
        for names in screens {
            let screen = probe.createScreen(names: names)
            root.addChild(screen)
            screen.view.frame = root.view.bounds
            root.view.addSubview(screen.view)
            screen.didMove(toParent: root)
        }
        addTeardownBlock { @MainActor in
            probe.open = []
            root.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }
    }

    private func openInTurn(_ names: String...) async throws {
        for (index, name) in names.enumerated() {
            probe.open.insert(name)
            try await settles(Array(names[...index]))
        }
        XCTAssertEqual(presented.map(name), names, "Each is over the one before")
    }

    /// Waits for exactly `names` to be up and at rest, in any order, then checks that they stay so.
    private func settles(_ names: [String], file: StaticString = #filePath, line: UInt = #line) async throws {
        let expected = names.sorted()
        try await eventually(file: file, line: line) { self.onScreen == expected }
        for _ in 0..<25 {
            try await Task.sleep(for: .milliseconds(20))
            note()
        }
        XCTAssertEqual(onScreen, expected, file: file, line: line)
    }

    private var onScreen: [String] {
        presented.map {
            let moving = $0.isBeingPresented || $0.isBeingDismissed || $0.viewIfLoaded?.window == nil
            return name($0) + (moving ? " moving" : "")
        }.sorted()
    }

    private func note() {
        for controller in presented where !seen.contains(where: { $0 === controller }) { seen.append(controller) }
    }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = ContinuousClock.now + .seconds(8)
        note()
        while !predicate() {
            guard ContinuousClock.now < deadline else {
                XCTFail("On screen: \(onScreen), received: \(probe.received)", file: file, line: line)
                throw CancellationError()
            }
            try await Task.sleep(for: .milliseconds(10))
            note()
        }
    }
}
