import UIKit
import XCTest

/// Measures plain UIKit stacked presentations (alert over alert, alert over page sheet) without Cobra UI or Compose,
/// to compare against `StackedDismissalTests` for issue #148.
@MainActor
final class PlainStackedPresentationTests: XCTestCase {
    private struct OpeningRecord {
        let index: Int
        let kind: String
        let duration: Duration
        let timedOut: Bool
        let isBeingPresented: Bool
        let hasPresenter: Bool
    }

    private let slowThreshold: Duration = .seconds(5)
    private let perOpeningTimeout: Duration = .seconds(30)
    private let pollInterval: Duration = .milliseconds(10)

    func testAlertOverAlertAndAlertOverPageSheetOpen() async throws {
        let (records, dismissTimeouts) = try await runPairs(cycles: 1)
        if let stuck = records.first(where: \.timedOut) {
            throw XCTSkip(
                "UIKit timed out on plain \(stuck.kind) opening #\(stuck.index) "
                    + "(isBeingPresented=\(stuck.isBeingPresented), hasPresenter=\(stuck.hasPresenter))"
            )
        }
        if dismissTimeouts > 0 {
            throw XCTSkip("UIKit timed out waiting for plain dismissal to settle (\(dismissTimeouts))")
        }
        XCTAssertEqual(records.count, 4)
    }

    func testMeasureAtLeastOneHundredPlainUIKitOpenings() async throws {
        let (records, dismissTimeouts) = try await runPairs(cycles: 30)
        XCTAssertGreaterThanOrEqual(records.count, 100)
        let slow = records.filter { $0.timedOut || $0.duration > slowThreshold }
        let timedOut = records.filter(\.timedOut)
        let longest = records.map(\.duration).max() ?? .zero
        let longestCompleted = records.filter { !$0.timedOut }.map(\.duration).max() ?? .zero
        print(
            "[PlainStackedPresentationTests] openings=\(records.count) slow(>5s)=\(slow.count) "
                + "timedOut(>30s)=\(timedOut.count) dismissTimeouts=\(dismissTimeouts) "
                + "max=\(secondsString(longest)) maxCompleted=\(secondsString(longestCompleted))"
        )
        for record in slow {
            print(
                "[PlainStackedPresentationTests] SLOW index=\(record.index) kind=\(record.kind) "
                    + "duration=\(secondsString(record.duration)) timedOut=\(record.timedOut) "
                    + "isBeingPresented=\(record.isBeingPresented) hasPresenter=\(record.hasPresenter)"
            )
        }
    }

    private func runPairs(cycles: Int) async throws -> ([OpeningRecord], Int) {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = try XCTUnwrap(scenes.first)
        let hiddenWindows = scene.windows.filter { !$0.isHidden }
        hiddenWindows.forEach { $0.isHidden = true }

        var activeWindow: UIWindow?
        var activeRoot: AppearingRootController?
        var dismissTimeouts = 0

        func makeFreshWindow() async throws -> (UIWindow, AppearingRootController) {
            let window = UIWindow(windowScene: scene)
            let root = AppearingRootController()
            window.rootViewController = root
            window.makeKeyAndVisible()
            activeWindow = window
            activeRoot = root
            try await waitUntil(timeout: .seconds(8), description: "root viewDidAppear") { root.hasAppeared }
            return (window, root)
        }

        func retireActiveWindow() {
            if let root = activeRoot {
                root.dismiss(animated: false)
            }
            if let window = activeWindow {
                window.isHidden = true
                window.rootViewController = nil
            }
            activeWindow = nil
            activeRoot = nil
        }

        addTeardownBlock { @MainActor in
            if let root = activeRoot, root.presentedViewController != nil {
                root.dismiss(animated: false)
                let end = ContinuousClock.now + .seconds(5)
                while root.presentedViewController != nil || root.transitionCoordinator != nil,
                      ContinuousClock.now < end {
                    try? await Task.sleep(for: .milliseconds(20))
                }
            }
            retireActiveWindow()
            hiddenWindows.forEach { $0.isHidden = false }
            hiddenWindows.first?.makeKeyAndVisible()
        }

        var (_, root) = try await makeFreshWindow()
        var records: [OpeningRecord] = []

        func recoverWindowIfTimedOut(_ record: OpeningRecord) async throws -> Bool {
            guard record.timedOut else { return false }
            print(
                "[PlainStackedPresentationTests] SLOW index=\(record.index) kind=\(record.kind) "
                    + "duration=\(secondsString(record.duration)) timedOut=true "
                    + "isBeingPresented=\(record.isBeingPresented) hasPresenter=\(record.hasPresenter) "
                    + "(resetting window)"
            )
            retireActiveWindow()
            (_, root) = try await makeFreshWindow()
            return true
        }

        func dismissOrReset(_ label: String, tracking controllers: [UIViewController]) async throws -> Bool {
            let settled = try await dismissAndSettle(root, tracking: controllers)
            guard !settled else { return false }
            dismissTimeouts += 1
            print(
                "[PlainStackedPresentationTests] DISMISS_TIMEOUT pair=\(label) "
                    + "after=\(secondsString(perOpeningTimeout)) (resetting window)"
            )
            retireActiveWindow()
            (_, root) = try await makeFreshWindow()
            return true
        }

        for _ in 1...cycles {
            // Pair 1: alert over alert.
            let lowerAlert = makeAlert(title: "Lower")
            let first = try await presentAndMeasure(
                lowerAlert, from: root, kind: "alert", index: records.count + 1
            )
            records.append(first)
            if try await recoverWindowIfTimedOut(first) { continue }

            let upperAlert = makeAlert(title: "Upper")
            let second = try await presentAndMeasure(
                upperAlert, from: lowerAlert, kind: "alert", index: records.count + 1
            )
            records.append(second)
            if try await recoverWindowIfTimedOut(second) { continue }

            if try await dismissOrReset("alert-over-alert", tracking: [lowerAlert, upperAlert]) { continue }

            // Pair 2: alert over page sheet.
            let sheet = UIViewController()
            sheet.view.backgroundColor = .systemBackground
            sheet.modalPresentationStyle = .pageSheet
            let third = try await presentAndMeasure(
                sheet, from: root, kind: "pageSheet", index: records.count + 1
            )
            records.append(third)
            if try await recoverWindowIfTimedOut(third) { continue }

            let overSheetAlert = makeAlert(title: "Over Sheet")
            let fourth = try await presentAndMeasure(
                overSheetAlert, from: sheet, kind: "alert", index: records.count + 1
            )
            records.append(fourth)
            if try await recoverWindowIfTimedOut(fourth) { continue }

            _ = try await dismissOrReset("alert-over-pageSheet", tracking: [sheet, overSheetAlert])
        }
        return (records, dismissTimeouts)
    }

    private func makeAlert(title: String) -> UIAlertController {
        let alert = UIAlertController(title: title, message: "Plain UIKit probe", preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default))
        return alert
    }

    private func presentAndMeasure(
        _ controller: UIViewController,
        from presenter: UIViewController,
        kind: String,
        index: Int
    ) async throws -> OpeningRecord {
        let started = ContinuousClock.now
        presenter.present(controller, animated: true)
        let deadline = started + perOpeningTimeout
        while controller.isBeingPresented || controller.presentingViewController == nil {
            guard ContinuousClock.now < deadline else {
                let elapsed = ContinuousClock.now - started
                return OpeningRecord(
                    index: index,
                    kind: kind,
                    duration: elapsed,
                    timedOut: true,
                    isBeingPresented: controller.isBeingPresented,
                    hasPresenter: controller.presentingViewController != nil
                )
            }
            try await Task.sleep(for: pollInterval)
        }
        return OpeningRecord(
            index: index,
            kind: kind,
            duration: ContinuousClock.now - started,
            timedOut: false,
            isBeingPresented: controller.isBeingPresented,
            hasPresenter: controller.presentingViewController != nil
        )
    }

    private func dismissAndSettle(
        _ root: UIViewController, tracking controllers: [UIViewController]
    ) async throws -> Bool {
        root.dismiss(animated: true)
        let deadline = ContinuousClock.now + perOpeningTimeout
        while !(root.presentedViewController == nil
            && root.transitionCoordinator == nil
            && controllers.allSatisfy { !$0.isBeingDismissed && $0.presentingViewController == nil }) {
            guard ContinuousClock.now < deadline else { return false }
            try await Task.sleep(for: pollInterval)
        }
        return true
    }

    private func waitUntil(timeout: Duration, description: String, _ predicate: () -> Bool) async throws {
        let deadline = ContinuousClock.now + timeout
        while !predicate() {
            guard ContinuousClock.now < deadline else {
                XCTFail("Timed out waiting for \(description) after \(secondsString(timeout))")
                throw CancellationError()
            }
            try await Task.sleep(for: pollInterval)
        }
    }

    private func secondsString(_ duration: Duration) -> String {
        let components = duration.components
        let seconds = Double(components.seconds) + Double(components.attoseconds) / 1e18
        return String(format: "%.2fs", seconds)
    }
}

private final class AppearingRootController: UIViewController {
    private(set) var hasAppeared = false

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        hasAppeared = true
    }
}
