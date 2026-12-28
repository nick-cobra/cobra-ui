import PackagingSample
import UIKit
import XCTest

/// Presses and renames Close on a sheet that its caller keeps, with UIKit's own presentation.
@MainActor
final class SheetCloseTests: XCTestCase {
    private var probe = SheetCloseProbe()
    private var screen = UIViewController()
    /// Every controller that UIKit was asked to present since `mount`, also one that left at once.
    private var asked: [UIViewController] { PresentationRequests.shared.asked }

    func testCloseWorksAgainWhenTheCallerKeepsTheSheet() async throws {
        try await mount()
        let sheet = try await openAtRest()
        for request in 1...2 {
            try pressClose()
            XCTAssertEqual(probe.requests, Int32(request))
            XCTAssertEqual(close?.isEnabled, false)
            try await eventually { self.close?.isEnabled == true }
            XCTAssertTrue(screen.presentedViewController === sheet)
        }
        await settle()
        XCTAssertEqual(asked, [sheet])
        XCTAssertEqual(probe.requests, 2)
    }

    func testCloseTakesTheSheetAwayWhenTheCallerAccepts() async throws {
        try await mount()
        let sheet = try await openAtRest()
        probe.accepts = true
        try pressClose()
        try await eventually { self.screen.presentedViewController == nil && sheet.viewIfLoaded?.window == nil }
        await settle()
        XCTAssertNil(screen.presentedViewController, "The sheet stays away")
        XCTAssertNil(probe.draft, "Its content has gone")
        XCTAssertEqual(asked, [sheet])
        XCTAssertEqual(probe.requests, 1)
    }

    func testASheetThatComesAndGoesAtOnceIsRecorded() async throws {
        try await mount()
        let sheet = try await openAtRest()
        let brief = UIViewController()
        sheet.present(brief, animated: false)
        XCTAssertTrue(sheet.presentedViewController === brief, "UIKit has taken it")
        sheet.dismiss(animated: false)
        // UIKit lets go of it only after this turn.
        try await eventually { sheet.presentedViewController == nil && brief.viewIfLoaded?.window == nil }
        XCTAssertTrue(screen.presentedViewController === sheet)
        XCTAssertEqual(asked, [sheet, brief])
    }

    func testANewCloseNameKeepsTheSheetAndWhatItRemembers() async throws {
        try await mount()
        let sheet = try await openAtRest()
        try await renamingCloseKeeps(sheet)
    }

    func testANewCloseNameKeepsASheetThatIsStillArriving() async throws {
        try await mount()
        // Slow, so that the sheet is still sliding in when its content is there.
        screen.view.window?.layer.speed = 0.05
        probe.open = true
        try await eventually { self.probe.draft != nil && self.screen.presentedViewController != nil }
        let sheet = try XCTUnwrap(screen.presentedViewController)
        try await renamingCloseKeeps(sheet, whileArriving: true)
    }

    func testChangingBetweenNoCloseAndCloseGivesANewSheet() async throws {
        try await mount()
        let first = try await openAtRest()
        probe.title = nil
        let second = try await atRest(after: first)
        XCTAssertNil(close)

        probe.title = "Close"
        let third = try await atRest(after: second)
        XCTAssertEqual(close?.accessibilityLabel, "Close")
        XCTAssertEqual(close?.isEnabled, true)
        XCTAssertEqual(asked, [first, second, third])
        XCTAssertEqual(probe.requests, 0)
    }

    /// Writes in `sheet`, gives Close a new name, and finds the same sheet with the same draft.
    private func renamingCloseKeeps(_ sheet: UIViewController, whileArriving: Bool = false) async throws {
        let draft = try XCTUnwrap(probe.draft)
        draft.text = "Kept"
        try require(sheet, isArriving: whileArriving)
        probe.title = "Cancel"
        try await eventually { self.close?.accessibilityLabel == "Cancel" }
        try require(sheet, isArriving: whileArriving)
        screen.view.window?.layer.speed = 1
        _ = try await atRest()
        await settle()
        XCTAssertTrue(screen.presentedViewController === sheet, "The sheet stays")
        XCTAssertEqual(asked, [sheet], "No other sheet was presented")
        XCTAssertTrue(probe.draft === draft, "The content still remembers its draft")
        XCTAssertEqual(probe.draft?.text, "Kept")
        XCTAssertEqual(close?.accessibilityLabel, "Cancel")
        XCTAssertEqual(probe.requests, 0)

        try pressClose()
        await settle()
        XCTAssertEqual(probe.requests, 1)
    }

    /// Ends the test otherwise, because it would then try another case than its name says.
    private func require(_ sheet: UIViewController, isArriving: Bool, line: UInt = #line) throws {
        guard sheet.isBeingPresented != isArriving else { return }
        XCTFail(isArriving ? "The sheet has already arrived" : "The sheet is still arriving", line: line)
        throw CancellationError()
    }

    private var close: UIBarButtonItem? {
        (screen.presentedViewController as? UINavigationController)?.topViewController?.navigationItem.leftBarButtonItem
    }

    private func pressClose() throws {
        UIButton(primaryAction: try XCTUnwrap(close?.primaryAction)).sendActions(for: .primaryActionTriggered)
    }

    private func mount() async throws {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        let probe = SheetCloseProbe()
        let screen = probe.createScreen()
        (self.probe, self.screen) = (probe, screen)
        PresentationRequests.shared.record()
        window.rootViewController = screen
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor in
            probe.open = false
            screen.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
            PresentationRequests.shared.stop()
        }
        try await eventually { screen.viewIfLoaded?.window != nil && screen.transitionCoordinator == nil }
    }

    private func openAtRest() async throws -> UIViewController {
        probe.open = true
        return try await atRest()
    }

    /// The sheet on screen once it has arrived, with its content. It is not `old`.
    private func atRest(after old: UIViewController? = nil) async throws -> UIViewController {
        try await eventually {
            guard let sheet = self.screen.presentedViewController, sheet !== old else { return false }
            return !sheet.isBeingPresented && !sheet.isBeingDismissed && sheet.viewIfLoaded?.window != nil
                && self.probe.draft != nil
        }
        return try XCTUnwrap(screen.presentedViewController)
    }

    /// Looks on for half a second, for what comes late.
    private func settle() async {
        try? await Task.sleep(for: .milliseconds(500))
    }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = ContinuousClock.now + .seconds(20)
        while !predicate() {
            guard ContinuousClock.now < deadline else {
                let sheet = screen.presentedViewController
                XCTFail(
                    "Presented: \(asked.count), Close: \(close?.accessibilityLabel ?? "none")"
                        + " enabled \(close?.isEnabled ?? false), requests: \(probe.requests),"
                        + " arriving: \(sheet?.isBeingPresented ?? false), leaving: \(sheet?.isBeingDismissed ?? false)",
                    file: file, line: line
                )
                throw CancellationError()
            }
            try await Task.sleep(for: .milliseconds(10))
        }
    }
}
