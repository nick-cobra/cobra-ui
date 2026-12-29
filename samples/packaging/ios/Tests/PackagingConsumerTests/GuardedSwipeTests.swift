import UIKit
import XCTest
@testable import PackagingApp

/// The UI tests read what a drag has done after a tap, so the page must count that tap only when everything has ended.
@MainActor
final class GuardedSwipeTests: XCTestCase {
    private var window: UIWindow?
    private var scene: GuardedSwipeScene?

    override func tearDown() async throws {
        scene?.retire()
        window?.isHidden = true
        window?.rootViewController = nil
    }

    func testATapIsCountedOnlyAfterThePageChange() async throws {
        let scene = try await show()
        scene.controller.popViewController(animated: true)
        XCTAssertNotNil(scene.controller.transitionCoordinator)
        scene.countTapOnceQuiet()
        let deadline = DispatchTime.now() + .seconds(8)
        while scene.controller.transitionCoordinator != nil {
            XCTAssertEqual(scene.state.taps, 0, "Counted during the page change")
            guard DispatchTime.now() < deadline else {
                return XCTFail("The page change did not end in 8 seconds")
            }
            try await Task.sleep(nanoseconds: 5_000_000)
        }
        try await until { scene.state.taps == 1 }
        XCTAssertEqual(scene.state.exits, 1)
    }

    func testATapIsCountedOnlyAfterTheGesture() async throws {
        let scene = try await show()
        let gesture = HeldGesture()
        scene.controller.view.addGestureRecognizer(gesture)
        scene.countTapOnceQuiet()
        try await Task.sleep(nanoseconds: 300_000_000)
        XCTAssertEqual(scene.state.taps, 0, "Counted during the gesture")
        gesture.isHeld = false
        try await until { scene.state.taps == 1 }
    }

    func testATapIsCountedOnlyAfterTwoQuietFramesInARow() async throws {
        let scene = try await show()
        var frames = [true, false, true, false, false], countedEarly = false
        scene.countTapOnceQuiet {
            countedEarly = countedEarly || scene.state.taps > 0
            return frames.isEmpty ? false : frames.removeFirst()
        }
        try await until { scene.state.taps == 1 }
        XCTAssertEqual(frames, [], "Counted before two quiet frames in a row")
        XCTAssertFalse(countedEarly)
    }

    /// UIKit changes the state of a gesture only for a real touch.
    private final class HeldGesture: UIGestureRecognizer {
        var isHeld = true
        override var state: UIGestureRecognizer.State {
            get { isHeld ? .changed : super.state }
            set { super.state = newValue }
        }
    }

    private func show() async throws -> GuardedSwipeScene {
        let windowScene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let scene = GuardedSwipeScene(), window = UIWindow(windowScene: windowScene)
        self.scene = scene
        self.window = window
        window.rootViewController = scene.controller
        window.makeKeyAndVisible()
        try await until {
            scene.controller.viewControllers.count == 2 && scene.controller.transitionCoordinator == nil
                && scene.controller.topViewController?.view.window != nil
        }
        return scene
    }

    private func until(_ condition: () -> Bool, line: UInt = #line) async throws {
        let deadline = Date(timeIntervalSinceNow: 8)
        while !condition() {
            guard Date() < deadline else { return XCTFail("Not reached in 8 seconds", line: line) }
            try await Task.sleep(nanoseconds: 10_000_000)
        }
    }
}
