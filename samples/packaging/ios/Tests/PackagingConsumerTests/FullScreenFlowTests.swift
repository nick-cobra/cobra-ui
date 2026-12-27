import PackagingSample
import UIKit
import XCTest

/// A full-screen step flow and the page that opened it, with UIKit's own presentation.
@MainActor
final class FullScreenFlowTests: XCTestCase {
    private var probe = FullScreenFlowProbe()
    private var screen = UIViewController()

    func testStepsStayActiveAndShowNewValues() async throws {
        try await mount()
        try await eventually { self.probe.step(name: "First")?.lifecycle == "RESUMED" }
        probe.send(value: 1)
        try await eventually { self.probe.step(name: "First")?.value == 1 }

        try await push("Second")
        try await eventually { self.probe.step(name: "Second")?.lifecycle == "RESUMED" }
        probe.send(value: 2)
        try await eventually { self.probe.step(name: "Second")?.value == 2 }
    }

    func testTheCallersOwnLifecycleIsPassedOnUnchanged() async throws {
        try await mount { $0.usesOwnLifecycle = true }
        try await eventually { self.probe.step(name: "First") != nil }
        probe.send(value: 1)
        await settle()
        XCTAssertEqual(probe.step(name: "First")?.lifecycle, "CREATED")
        XCTAssertEqual(probe.step(name: "First")?.value, 0)
    }

    func testStepsFollowLightAndDark() async throws {
        try await mount()
        try await shows("First", dark: false)
        try setSystem(.dark)
        try await shows("First", dark: true)

        try await push("Second")
        try await shows("Second", dark: true)
        try setSystem(.light)
        try await shows("Second", dark: false)

        // Under "Second" it was in no window. It has the right colours once it is back.
        probe.steps = ["First"]
        try await atRest(depth: 1)
        try await shows("First", dark: false)
        try setSystem(.dark)
        try await shows("First", dark: true)
    }

    func testAThemeThatTheCallerSetStays() async throws {
        for dark in [true, false] {
            try await mount { $0.forcedDark = KotlinBoolean(bool: dark) }
            try await shows("First", dark: dark)
            for style in [UIUserInterfaceStyle.dark, .light] {
                try setSystem(style)
                await settle()
                try await shows("First", dark: dark)
            }
        }
    }

    func testTheFlowCoversThePageAndDecidesTheStatusBar() async throws {
        try await mount()
        let flow = try XCTUnwrap(screen.presentedViewController as? UINavigationController)
        XCTAssertNotNil(screen.view.window, "The page stays in the window")
        XCTAssertTrue(flow.modalPresentationCapturesStatusBarAppearance)
        XCTAssertTrue(flow.view.isOpaque)
        XCTAssertEqual(flow.view.backgroundColor, .systemBackground)
        XCTAssertEqual(flow.view.convert(flow.view.bounds, to: nil), try XCTUnwrap(screen.view.window).bounds)
    }

    private func shows(_ step: String, dark: Bool, file: StaticString = #filePath, line: UInt = #line) async throws {
        try await eventually(file: file, line: line) {
            guard let shown = self.probe.step(name: step) else { return false }
            return shown.callerIsDark == dark && shown.ownIsDark == dark
        }
    }

    /// Changes the window's traits, as the system does when it goes dark.
    private func setSystem(_ style: UIUserInterfaceStyle) throws {
        try XCTUnwrap(screen.presentedViewController?.view.window).overrideUserInterfaceStyle = style
    }

    private func push(_ step: String) async throws {
        probe.steps += [step]
        try await atRest(depth: probe.steps.count)
    }

    private func mount(_ prepare: (FullScreenFlowProbe) -> Void = { _ in }) async throws {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        window.overrideUserInterfaceStyle = .light
        let probe = FullScreenFlowProbe()
        prepare(probe)
        let screen = probe.createScreen()
        (self.probe, self.screen) = (probe, screen)
        window.rootViewController = screen
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor in
            screen.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }
        try await atRest(depth: 1)
    }

    private func atRest(depth: Int) async throws {
        try await eventually {
            guard let flow = self.screen.presentedViewController as? UINavigationController else { return false }
            return !flow.isBeingPresented && flow.viewControllers.count == depth && flow.transitionCoordinator == nil
                && flow.topViewController?.viewIfLoaded?.window != nil
        }
    }

    /// Looks on for half a second, for what comes late.
    private func settle() async { try? await Task.sleep(for: .milliseconds(500)) }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = ContinuousClock.now + .seconds(10)
        while !predicate() {
            guard ContinuousClock.now < deadline else {
                let steps = ["First", "Second"].compactMap { name in
                    probe.step(name: name).map {
                        "\(name): \($0.lifecycle), value \($0.value), dark \($0.callerIsDark) and \($0.ownIsDark)"
                    }
                }
                XCTFail(steps.joined(separator: "; "), file: file, line: line)
                throw CancellationError()
            }
            try await Task.sleep(for: .milliseconds(10))
        }
    }
}
