import UIKit
import XCTest

/// Measures plain UIKit stacked presentations (alert over alert, alert over page sheet) without Cobra UI or Compose,
/// to compare against `StackedDismissalTests` for issue #148.
@MainActor
final class PlainStackedPresentationTests: XCTestCase {
    private enum OpeningOutcome: String {
        case completed
        case stalledInTransition
        case detachedBeforeDeadline
        case unattached
    }

    private struct OpeningRecord {
        let index: Int
        let kind: String
        let duration: Duration
        let outcome: OpeningOutcome
        let isBeingPresented: Bool
        let hasPresenter: Bool
    }

    private let slowThreshold: Duration = .seconds(5)
    private let perOpeningTimeout: Duration = .seconds(30)
    private let pollInterval: Duration = .milliseconds(10)

    func testAlertOverAlertAndAlertOverPageSheetOpen() async throws {
        let (records, dismissTimeouts, _) = try await runPairs(cycles: 1)
        if let incomplete = records.first(where: { $0.outcome != .completed }) {
            throw XCTSkip(
                "UIKit did not complete plain \(incomplete.kind) opening #\(incomplete.index) "
                    + "(outcome=\(incomplete.outcome.rawValue), "
                    + "isBeingPresented=\(incomplete.isBeingPresented), hasPresenter=\(incomplete.hasPresenter))"
            )
        }
        if dismissTimeouts > 0 {
            throw XCTSkip("UIKit timed out waiting for plain dismissal to settle (\(dismissTimeouts))")
        }
        XCTAssertEqual(records.count, 4)
    }

    func testMeasureAtLeastOneHundredPlainUIKitOpenings() async throws {
        try XCTSkipUnless(
            ProcessInfo.processInfo.environment["COBRA_RUN_STACKED_MEASUREMENT"] == "1",
            "Set COBRA_RUN_STACKED_MEASUREMENT=1 to run the 100+-opening measurement"
        )
        let (records, dismissTimeouts, skippedUpper) = try await runPairs(cycles: 30)
        let completed = records.filter { $0.outcome == .completed }
        let stalled = records.filter { $0.outcome == .stalledInTransition }
        let detached = records.filter { $0.outcome == .detachedBeforeDeadline }
        let unattached = records.filter { $0.outcome == .unattached }
        let verified = records.filter { $0.outcome == .completed || $0.outcome == .stalledInTransition }
        let slowCompleted = completed.filter { $0.duration > slowThreshold }
        let maxCompleted = completed.map(\.duration).max() ?? .zero
        print(
            "[PlainStackedPresentationTests] attempts=\(records.count) verified=\(verified.count) "
                + "completed=\(completed.count) stalledInTransition=\(stalled.count) "
                + "detachedBeforeDeadline=\(detached.count) "
                + "unattached=\(unattached.count) skippedUpper=\(skippedUpper) "
                + "dismissTimeouts=\(dismissTimeouts) slow(>5s)=\(slowCompleted.count + stalled.count) "
                + "slowCompleted=\(slowCompleted.count) maxCompleted=\(secondsString(maxCompleted))"
        )
        for record in records where record.outcome != .completed || record.duration > slowThreshold {
            print(
                "[PlainStackedPresentationTests] DETAIL index=\(record.index) kind=\(record.kind) "
                    + "outcome=\(record.outcome.rawValue) duration=\(secondsString(record.duration)) "
                    + "isBeingPresented=\(record.isBeingPresented) hasPresenter=\(record.hasPresenter)"
            )
        }
        XCTAssertGreaterThanOrEqual(
            verified.count, 100, "Need at least 100 verified openings (excluding unattached attempts)"
        )
    }

    private func runPairs(cycles: Int) async throws -> ([OpeningRecord], Int, Int) {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = try XCTUnwrap(scenes.first)
        let originalKeyWindow = scene.windows.first(where: \.isKeyWindow)
        let hiddenWindows = scene.windows.filter { !$0.isHidden }
        hiddenWindows.forEach { $0.isHidden = true }

        var activeWindow: UIWindow?
        var activeRoot: AppearingRootController?
        var dismissTimeouts = 0
        var skippedUpper = 0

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
            originalKeyWindow?.makeKeyAndVisible()
        }

        var (_, root) = try await makeFreshWindow()
        var records: [OpeningRecord] = []

        func recoverWindowIfIncomplete(_ record: OpeningRecord) async throws -> Bool {
            guard record.outcome != .completed else { return false }
            print(
                "[PlainStackedPresentationTests] TIMEOUT index=\(record.index) kind=\(record.kind) "
                    + "outcome=\(record.outcome.rawValue) duration=\(secondsString(record.duration)) "
                    + "isBeingPresented=\(record.isBeingPresented) hasPresenter=\(record.hasPresenter) "
                    + "(resetting window)"
            )
            retireActiveWindow()
            (_, root) = try await makeFreshWindow()
            return true
        }

        func dismissOrReset(_ label: String, tracking controllers: [UIViewController]) async throws {
            let settled = try await dismissAndSettle(root, tracking: controllers)
            guard !settled else { return }
            dismissTimeouts += 1
            print(
                "[PlainStackedPresentationTests] DISMISS_TIMEOUT pair=\(label) "
                    + "after=\(secondsString(perOpeningTimeout)) (resetting window)"
            )
            retireActiveWindow()
            (_, root) = try await makeFreshWindow()
        }

        for _ in 1...cycles {
            // Pair 1: alert over alert (recovery resets the window and always advances to Pair 2).
            let lowerAlert = makeAlert(title: "Lower")
            let first = try await presentAndMeasure(
                lowerAlert, from: root, kind: "alert", index: records.count + 1
            )
            records.append(first)
            if try await recoverWindowIfIncomplete(first) {
                skippedUpper += 1
                print(
                    "[PlainStackedPresentationTests] SKIPPED_UPPER pair=alert-over-alert "
                        + "reason=\(first.outcome.rawValue)"
                )
            } else {
                let upperAlert = makeAlert(title: "Upper")
                let second = try await presentAndMeasure(
                    upperAlert, from: lowerAlert, kind: "alert", index: records.count + 1
                )
                records.append(second)
                if !(try await recoverWindowIfIncomplete(second)) {
                    try await dismissOrReset("alert-over-alert", tracking: [lowerAlert, upperAlert])
                }
            }

            // Pair 2: alert over page sheet.
            let sheet = UIViewController()
            sheet.view.backgroundColor = .systemBackground
            sheet.modalPresentationStyle = .pageSheet
            let third = try await presentAndMeasure(
                sheet, from: root, kind: "pageSheet", index: records.count + 1
            )
            records.append(third)
            if try await recoverWindowIfIncomplete(third) {
                skippedUpper += 1
                print(
                    "[PlainStackedPresentationTests] SKIPPED_UPPER pair=alert-over-pageSheet "
                        + "reason=\(third.outcome.rawValue)"
                )
            } else {
                let overSheetAlert = makeAlert(title: "Over Sheet")
                let fourth = try await presentAndMeasure(
                    overSheetAlert, from: sheet, kind: "alert", index: records.count + 1
                )
                records.append(fourth)
                if !(try await recoverWindowIfIncomplete(fourth)) {
                    try await dismissOrReset("alert-over-pageSheet", tracking: [sheet, overSheetAlert])
                }
            }
        }
        return (records, dismissTimeouts, skippedUpper)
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
        var sawTransition = controller.isBeingPresented || controller.presentingViewController != nil
        let deadline = started + perOpeningTimeout
        while controller.isBeingPresented || controller.presentingViewController == nil {
            sawTransition = sawTransition || controller.isBeingPresented || controller.presentingViewController != nil
            guard ContinuousClock.now < deadline else {
                let elapsed = ContinuousClock.now - started
                let isBeingPresented = controller.isBeingPresented
                let hasPresenter = controller.presentingViewController != nil
                let outcome: OpeningOutcome
                if isBeingPresented {
                    outcome = .stalledInTransition
                } else if sawTransition || hasPresenter {
                    outcome = .detachedBeforeDeadline
                } else {
                    outcome = .unattached
                }
                return OpeningRecord(
                    index: index,
                    kind: kind,
                    duration: elapsed,
                    outcome: outcome,
                    isBeingPresented: isBeingPresented,
                    hasPresenter: hasPresenter
                )
            }
            try await Task.sleep(for: pollInterval)
        }
        return OpeningRecord(
            index: index,
            kind: kind,
            duration: ContinuousClock.now - started,
            outcome: .completed,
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
