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
    }

    private let slowThreshold: Duration = .seconds(5)
    private let perOpeningTimeout: Duration = .seconds(30)
    private let pollInterval: Duration = .milliseconds(10)

    func testAlertOverAlertAndAlertOverPageSheetOpen() async throws {
        let records = try await runPairs(cycles: 1, failOnTimeout: true)
        XCTAssertEqual(records.count, 4)
    }

    func testMeasureAtLeastOneHundredPlainUIKitOpenings() async throws {
        let records = try await runPairs(cycles: 30, failOnTimeout: false)
        XCTAssertGreaterThanOrEqual(records.count, 100)
        let slow = records.filter { $0.timedOut || $0.duration > slowThreshold }
        let timedOut = records.filter(\.timedOut)
        let longest = records.map(\.duration).max() ?? .zero
        let longestCompleted = records.filter { !$0.timedOut }.map(\.duration).max() ?? .zero
        print(
            "[PlainStackedPresentationTests] openings=\(records.count) slow(>5s)=\(slow.count) "
                + "timedOut(>30s)=\(timedOut.count) max=\(secondsString(longest)) "
                + "maxCompleted=\(secondsString(longestCompleted))"
        )
        for record in slow {
            print(
                "[PlainStackedPresentationTests] SLOW index=\(record.index) kind=\(record.kind) "
                    + "duration=\(secondsString(record.duration)) timedOut=\(record.timedOut)"
            )
        }
    }

    private func runPairs(cycles: Int, failOnTimeout: Bool) async throws -> [OpeningRecord] {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = try XCTUnwrap(scenes.first)
        let hiddenWindows = scene.windows.filter { !$0.isHidden }
        hiddenWindows.forEach { $0.isHidden = true }

        var activeWindow: UIWindow?
        var activeRoot: AppearingRootController?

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
                    + "duration=\(secondsString(record.duration)) timedOut=true (resetting window)"
            )
            retireActiveWindow()
            (_, root) = try await makeFreshWindow()
            return true
        }

        for _ in 1...cycles {
            // Pair 1: alert over alert.
            let lowerAlert = makeAlert(title: "Lower")
            let first = try await presentAndMeasure(
                lowerAlert, from: root, kind: "alert", index: records.count + 1, failOnTimeout: failOnTimeout
            )
            records.append(first)
            if try await recoverWindowIfTimedOut(first) { continue }

            let upperAlert = makeAlert(title: "Upper")
            let second = try await presentAndMeasure(
                upperAlert, from: lowerAlert, kind: "alert", index: records.count + 1, failOnTimeout: failOnTimeout
            )
            records.append(second)
            if try await recoverWindowIfTimedOut(second) { continue }

            try await dismissAndSettle(root, tracking: [lowerAlert, upperAlert], failOnTimeout: failOnTimeout)

            // Pair 2: alert over page sheet.
            let sheet = UIViewController()
            sheet.view.backgroundColor = .systemBackground
            sheet.modalPresentationStyle = .pageSheet
            let third = try await presentAndMeasure(
                sheet, from: root, kind: "pageSheet", index: records.count + 1, failOnTimeout: failOnTimeout
            )
            records.append(third)
            if try await recoverWindowIfTimedOut(third) { continue }

            let overSheetAlert = makeAlert(title: "Over Sheet")
            let fourth = try await presentAndMeasure(
                overSheetAlert, from: sheet, kind: "alert", index: records.count + 1, failOnTimeout: failOnTimeout
            )
            records.append(fourth)
            if try await recoverWindowIfTimedOut(fourth) { continue }

            try await dismissAndSettle(root, tracking: [sheet, overSheetAlert], failOnTimeout: failOnTimeout)
        }
        return records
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
        index: Int,
        failOnTimeout: Bool
    ) async throws -> OpeningRecord {
        let started = ContinuousClock.now
        presenter.present(controller, animated: true)
        let deadline = started + perOpeningTimeout
        while controller.isBeingPresented || controller.presentingViewController == nil {
            guard ContinuousClock.now < deadline else {
                let elapsed = ContinuousClock.now - started
                if failOnTimeout {
                    XCTFail(
                        "Plain \(kind) opening #\(index) did not finish within \(secondsString(perOpeningTimeout)) "
                            + "(isBeingPresented=\(controller.isBeingPresented), "
                            + "hasPresenter=\(controller.presentingViewController != nil))"
                    )
                    throw CancellationError()
                }
                return OpeningRecord(index: index, kind: kind, duration: elapsed, timedOut: true)
            }
            try await Task.sleep(for: pollInterval)
        }
        return OpeningRecord(index: index, kind: kind, duration: ContinuousClock.now - started, timedOut: false)
    }

    private func dismissAndSettle(
        _ root: UIViewController, tracking controllers: [UIViewController], failOnTimeout: Bool
    ) async throws {
        root.dismiss(animated: true)
        let deadline = ContinuousClock.now + perOpeningTimeout
        while !(root.presentedViewController == nil
            && root.transitionCoordinator == nil
            && controllers.allSatisfy { !$0.isBeingDismissed && $0.presentingViewController == nil }) {
            guard ContinuousClock.now < deadline else {
                if failOnTimeout {
                    XCTFail("Timed out waiting for dismissal to settle after \(secondsString(perOpeningTimeout))")
                    throw CancellationError()
                }
                return
            }
            try await Task.sleep(for: pollInterval)
        }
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
