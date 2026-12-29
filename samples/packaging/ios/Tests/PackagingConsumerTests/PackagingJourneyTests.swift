import PackagingSample
import SwiftUI
import UIKit
import XCTest
@testable import PackagingApp

@MainActor
final class PackagingJourneyTests: XCTestCase {
    func testLiveSystemTextSizeReflowsTheRetainedGalleryAndPresentedSheet() async throws {
        guard #available(iOS 17.0, *) else { throw XCTSkip("Window trait overrides require iOS 17") }
        let state = PackagingGalleryState()
        let gallery = PackagingControllersKt.createPackagingGalleryController(
            state: state, onAppearanceChanged: {}, onTaskRemoved: {}
        )
        let window = try makeWindow()
        window.traitOverrides.preferredContentSizeCategory = .large
        window.rootViewController = gallery
        window.makeKeyAndVisible()
        defer { state.sheet.visible = false; window.isHidden = true; window.rootViewController = nil }
        func height(_ label: String, in root: UIView) -> CGFloat {
            accessibleElements(in: root).first { $0.accessibilityLabel == label }?.accessibilityFrame.height ?? 0
        }
        try await eventually { height("Component gallery", in: gallery.view) > 0 }
        let normalGallery = height("Component gallery", in: gallery.view)
        state.sheet.visible = true
        try await eventually { gallery.presentedViewController?.view.window === window }
        let sheet = try XCTUnwrap(gallery.presentedViewController)
        try await eventually { height("Sheet form", in: sheet.view) > 0 }
        let normalSheet = height("Sheet form", in: sheet.view)
        window.traitOverrides.preferredContentSizeCategory = .accessibilityMedium
        window.layoutIfNeeded()
        XCTAssertEqual(gallery.traitCollection.preferredContentSizeCategory, .accessibilityMedium)
        NotificationCenter.default.post(name: UIContentSizeCategory.didChangeNotification, object: nil)
        try await eventually { height("Component gallery", in: gallery.view) > normalGallery * 1.3 }
        try await eventually { height("Sheet form", in: sheet.view) > normalSheet * 1.3 }
        XCTAssertTrue(gallery.presentedViewController === sheet, "A text-size change must retain the presentation")
        XCTAssertEqual(state.pickers.date?.description, "2026-07-14")
        window.traitOverrides.preferredContentSizeCategory = .large
        window.layoutIfNeeded()
        NotificationCenter.default.post(name: UIContentSizeCategory.didChangeNotification, object: nil)
        try await eventually { abs(height("Component gallery", in: gallery.view) - normalGallery) < 1 }
        try await eventually { abs(height("Sheet form", in: sheet.view) - normalSheet) < 1 }
        XCTAssertTrue(gallery.presentedViewController === sheet)
    }

    func testRepeatedNativeSheetsDoNotAccumulateRetiredControllersAndRecordBoundedTimings() async throws {
        // Assert reclamation after the measurement frame has released its caller references.
        let (released, releasedHost, recorded) = try await measureSheetCycles()
        let deadline = ContinuousClock.now + .seconds(8)
        var collections = 0
        repeat {
            SampleRuntimeProbeKt.collectSampleGarbage()
            collections += 1
            try await Task.sleep(for: .milliseconds(20))
        } while autoreleasepool(invoking: { releasedHost.value != nil || released.contains { $0.value != nil } })
            && ContinuousClock.now < deadline
        XCTAssertTrue(autoreleasepool { releasedHost.value == nil && released.allSatisfy { $0.value == nil } })
        var metrics = recorded
        metrics["retirementCollections"] = collections
        metrics["survivingPresentationsAfterOwnerRetirement"] = released.filter { $0.value != nil }.count
        metrics["survivingCallerControllers"] = releasedHost.value == nil ? 0 : 1
        let data = try JSONSerialization.data(withJSONObject: metrics, options: [.sortedKeys])
        print("COBRA_UI_PRESENTATION_METRICS \(String(decoding: data, as: UTF8.self))")
    }

    private func measureSheetCycles() async throws -> ([WeakSampleController], WeakSampleController, [String: Any]) {
        let probe = SheetControllerProbe()
        var host: UIViewController? = autoreleasepool { probe.createController() }
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer { probe.state.visible = false; window.isHidden = true; window.rootViewController = nil }
        var released: [WeakSampleController] = []
        var presentationMilliseconds: [Double] = []
        var dismissalMilliseconds: [Double] = []
        var retiredCounts: [Int] = []
        for iteration in 0..<8 {
            let observations = probe.observations
            let start = ProcessInfo.processInfo.systemUptime
            probe.state.visible = true
            try await eventually {
                probe.observations > observations && host?.presentedViewController?.view.window === window
                    && host?.presentedViewController?.transitionCoordinator == nil
            }
            let shown = ProcessInfo.processInfo.systemUptime
            let presented = observedSheetReference(probe)
            released.append(presented)
            probe.state.visible = false
            try await eventually {
                host?.presentedViewController == nil && presented.value?.viewIfLoaded?.window == nil
                    && presented.value?.transitionCoordinator == nil
            }
            let dismissed = ProcessInfo.processInfo.systemUptime
            probe.clearDismissedController()
            if iteration >= 2 {
                presentationMilliseconds.append((shown - start) * 1_000)
                dismissalMilliseconds.append((dismissed - shown) * 1_000)
            }
            for _ in 0..<3 {
                SampleRuntimeProbeKt.collectSampleGarbage()
                try await Task.sleep(for: .milliseconds(20))
            }
            let retained = released.filter { $0.value != nil }.count
            retiredCounts.append(retained)
            XCTAssertLessThanOrEqual(retained, 1, "Retired presentations must not accumulate under a live caller")
        }
        let releasedHost = WeakSampleController(host)
        probe.retire()
        // Retire the feature while its root still receives Compose frames.
        try await Task.sleep(for: .milliseconds(100))
        window.rootViewController = nil
        host = nil
        let metrics: [String: Any] = [
            "warmupCycles": 2, "measuredCycles": 6, "pollMilliseconds": 20,
            "presentationMilliseconds": presentationMilliseconds, "dismissalMilliseconds": dismissalMilliseconds,
            "retiredCountsWhileCallerAlive": retiredCounts
        ]
        return (released, releasedHost, metrics)
    }

    func testSwiftUITabShellWindowReplacementControl() async throws {
        let window = try makeWindow()
        let old = autoreleasepool {
            let shell = UIHostingController(rootView: TabView {
                Text("One").tabItem { Text("First") }
                Text("Two").tabItem { Text("Second") }
            })
            window.rootViewController = shell
            return WeakSampleController(shell)
        }
        window.makeKeyAndVisible()
        window.rootViewController?.view.layoutIfNeeded()
        try await Task.sleep(for: .milliseconds(100))
        window.rootViewController = UIHostingController(rootView: Text("Replacement"))
        defer { window.isHidden = true; window.rootViewController = nil }
        try await eventually { old.value == nil }
    }

    func testRepeatedNativeRoundTripsReleaseDestinationsAndRecordBoundedTimings() async throws {
        let scene = PackagingScene()
        let window = try makeWindow()
        let navigation = scene.navigationController
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        navigation.view.layoutIfNeeded()
        defer { scene.retire(); window.isHidden = true; window.rootViewController = nil }
        let root = try XCTUnwrap(navigation.topViewController)
        var released: [WeakSampleController] = []
        var pushMilliseconds: [Double] = []
        var returnMilliseconds: [Double] = []
        for iteration in 0..<8 {
            let count = scene.outcomes.count
            let start = ProcessInfo.processInfo.systemUptime
            scene.openTask(id: "task-a")
            navigation.view.layoutIfNeeded()
            try await eventually { scene.outcomes.count == count + 2 }
            let shown = ProcessInfo.processInfo.systemUptime
            XCTAssertFalse(navigation.topViewController === root)
            released.append(WeakSampleController(navigation.topViewController))
            navigation.popViewController(animated: false)
            navigation.view.layoutIfNeeded()
            try await eventually { navigation.topViewController === root && scene.outcomes.count == count + 4 }
            let returned = ProcessInfo.processInfo.systemUptime
            XCTAssertEqual(navigation.viewControllers.count, 1)
            if iteration >= 2 {
                pushMilliseconds.append((shown - start) * 1_000)
                returnMilliseconds.append((returned - shown) * 1_000)
            }
        }
        // Kotlin/Native keeps unreachable interop wrappers until its next collection, up to 10 seconds away.
        try await eventually {
            SampleRuntimeProbeKt.collectSampleGarbage()
            return released.allSatisfy { $0.value == nil }
        }
        let metrics: [String: Any] = [
            "warmupCycles": 2, "measuredCycles": 6, "pollMilliseconds": 20,
            "pushMilliseconds": pushMilliseconds, "returnMilliseconds": returnMilliseconds,
            "retainedRoots": navigation.viewControllers.count,
            "survivingDestinations": released.filter { $0.value != nil }.count
        ]
        let data = try JSONSerialization.data(withJSONObject: metrics, options: [.sortedKeys])
        print("COBRA_UI_ROUNDTRIP_METRICS \(String(decoding: data, as: UTF8.self))")
    }

    func testShellRemountRetainsItsNativeSelectionDetailAndOrigin() async throws {
        let scene = PackagingScene()
        scene.selectedTab = "tasks"
        let window = try makeWindow()
        let releasedShell = autoreleasepool {
            let shell = scene.makeShellController()
            window.rootViewController = shell
            return WeakSampleController(shell)
        }
        window.makeKeyAndVisible()
        defer { scene.retire(); window.isHidden = true; window.rootViewController = nil }
        try await eventually { self.firstTabController(in: window.rootViewController)?.selectedIndex == 1 }
        let navigation = scene.navigationController
        let root = try XCTUnwrap(navigation.topViewController)
        scene.openTask(id: "task-a")
        let detail = try XCTUnwrap(navigation.topViewController)
        XCTAssertFalse(detail === root)
        try await eventually { scene.outcomes.count == 2 }
        let outcomes = scene.outcomes

        window.rootViewController = nil
        window.rootViewController = scene.makeShellController()
        try await eventually { self.firstTabController(in: window.rootViewController)?.selectedIndex == 1 }
        try await eventually { navigation.view.window === window }
        XCTAssertEqual(scene.selectedTab, "tasks")
        XCTAssertTrue(navigation.topViewController === detail)
        XCTAssertTrue(navigation.viewControllers.first === root)
        XCTAssertEqual(scene.outcomes, outcomes, "A physical shell remount must not invent a pop")
        SampleRuntimeProbeKt.collectSampleGarbage()
        try await eventually { releasedShell.value == nil }

        navigation.popViewController(animated: false)
        try await eventually { navigation.topViewController === root }
        XCTAssertEqual(scene.tasks.title(taskId: "task-a"), "Sketch onboarding")
    }

    private func firstTabController(in controller: UIViewController?) -> UITabBarController? {
        if let tabs = controller as? UITabBarController { return tabs }
        for child in controller?.children ?? [] {
            if let found = firstTabController(in: child) { return found }
        }
        return nil
    }

    private func observedSheetReference(_ probe: SheetControllerProbe) -> WeakSampleController {
        autoreleasepool { WeakSampleController(probe.presentedController) }
    }

    private final class WeakSampleController {
        weak var value: UIViewController?
        init(_ value: UIViewController?) { self.value = value }
    }

    func testExportedNavigationContractRequiresTheExactCommittedParent() {
        let host = NavigationHostId(
            contextId: NavigationContextId(value: "workspace"),
            mountId: NavigationMountId(value: "phone"), tab: nil
        )
        let source = NavigationEntryAddress(host: host, entryId: NavigationEntryId(value: "editor"))
        let identity = NavigationRequestIdentity(source: source, operationId: NavigationOperationId(value: "back-1"))
        let parent = NavigationEntryAddress(host: host, entryId: NavigationEntryId(value: "list"))
        let request = NavigationRequest(identity: identity, operation: NavigationOperationPop(parentId: parent.entryId))
        XCTAssertNil(request.committedEntry(outcome: NavigationOutcomeAccepted(request: identity)))
        XCTAssertNil(request.committedEntry(outcome: NavigationOutcomeCancelled(request: identity)))
        XCTAssertNil(request.committedEntry(outcome: NavigationOutcomeRejected(request: identity)))
        XCTAssertEqual(request.committedEntry(outcome: NavigationOutcomeCommitted(request: identity, visibleEntry: parent)), parent)
        XCTAssertNil(request.committedEntry(outcome: NavigationOutcomeCommitted(request: identity, visibleEntry: source)))
    }

    func testExportedIdentityAndComposeFactoryUseOneNativeStack() throws {
        let scene = PackagingScene()
        let window = try makeWindow()
        window.rootViewController = scene.navigationController
        window.makeKeyAndVisible()
        scene.navigationController.view.layoutIfNeeded()
        defer { window.isHidden = true }
        let navigation = scene.navigationController
        let root = navigation.topViewController!
        root.loadViewIfNeeded()
        XCTAssertEqual(root.title, "tasks")
        XCTAssertTrue(root.view.window === window)

        scene.openTask(id: "task-a")
        navigation.view.layoutIfNeeded()
        let firstDetail = navigation.topViewController!
        firstDetail.loadViewIfNeeded()
        XCTAssertEqual(firstDetail.title, "task-a")
        XCTAssertTrue(firstDetail.view.window === window)
        XCTAssertTrue(navigation.popViewController(animated: false) === firstDetail)
        navigation.view.layoutIfNeeded()
        XCTAssertTrue(navigation.topViewController === root)

        scene.openTask(id: "task-b")
        navigation.view.layoutIfNeeded()
        XCTAssertEqual(navigation.topViewController?.title, "task-b")
        XCTAssertFalse(navigation.topViewController === firstDetail)
        navigation.popViewController(animated: false)
        navigation.view.layoutIfNeeded()
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertNil(navigation.popViewController(animated: false))
    }

    func testNativePresentationKeepsTheOriginatingRoot() async throws {
        let scene = PackagingScene()
        let window = try makeWindow()
        window.rootViewController = scene.navigationController
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        let root = scene.navigationController.topViewController

        scene.showConfirmation()
        try await eventually { scene.navigationController.presentedViewController is UIAlertController }
        let alert = scene.navigationController.presentedViewController as? UIAlertController
        XCTAssertEqual(alert?.title, "Complete task?")
        XCTAssertEqual(alert?.actions.map(\.title), ["Complete", "Cancel"])
        scene.navigationController.dismiss(animated: false)
        try await eventually { scene.navigationController.presentedViewController == nil }
        XCTAssertTrue(scene.navigationController.topViewController === root)
    }

    func testTasksConfirmationIsPresentedOnceByTheTasksListAfterBothTabsHaveOpened() async throws {
        try await checkOneConfirmation(from: "tasks") { $0.showConfirmation() }
    }

    func testGalleryConfirmationIsPresentedOnceByTheGalleryAfterBothTabsHaveOpened() async throws {
        try await checkOneConfirmation(from: "gallery") { $0.gallery.confirmation.visible = true }
    }

    private func checkOneConfirmation(from tab: String, ask: (PackagingScene) -> Void) async throws {
        let scene = PackagingScene()
        let window = try makeWindow()
        window.rootViewController = scene.makeShellController()
        window.makeKeyAndVisible()
        defer {
            window.rootViewController?.dismiss(animated: false)
            scene.retire()
            window.isHidden = true
            window.rootViewController = nil
        }
        let list = try XCTUnwrap(scene.navigationController.topViewController)
        func shows(_ label: String, in controller: UIViewController) -> Bool {
            controller.viewIfLoaded?.window === window &&
                accessibleElements(in: controller.view).contains { $0.accessibilityLabel == label }
        }
        // Open both tabs, so that both screens are composed, and finish on the one that asks.
        for next in tab == "tasks" ? ["gallery", "tasks"] : ["gallery", "tasks", "gallery"] {
            scene.selectedTab = next
            try await eventually {
                next == "tasks" ? shows("Your tasks", in: list) : shows("Component gallery", in: scene.galleryController)
            }
        }

        // UIKit reports the window's root as the presenter, so record which controller asked it to present.
        var presenters: [UIViewController] = []
        let stopRecording = try recordAlertPresentations { presenters.append($0) }
        defer { stopRecording() }
        func alerts() -> [UIAlertController] {
            guard let first = window.rootViewController?.presentedViewController else { return [] }
            return sequence(first: first, next: { $0.presentedViewController }).compactMap { $0 as? UIAlertController }
        }
        ask(scene)
        try await eventually { !alerts().isEmpty }
        // A second screen can only present once the first alert has settled.
        try await Task.sleep(for: .seconds(2))
        XCTAssertEqual(alerts().map(\.title), ["Complete task?"], "One request must show one alert")
        let asker = tab == "tasks" ? list : scene.galleryController
        XCTAssertEqual(presenters.count, 1, "One request must present once: \(presenters)")
        XCTAssertTrue(presenters.first === asker, "Only the screen that asked may present: \(presenters)")
    }

    /// Reports the controller that receives each request to present an alert, until the returned closure runs.
    private func recordAlertPresentations(_ record: @escaping (UIViewController) -> Void) throws -> () -> Void {
        typealias Completion = @convention(block) () -> Void
        typealias Present = @convention(c) (UIViewController, Selector, UIViewController, Bool, Completion?) -> Void
        let selector = #selector(UIViewController.present(_:animated:completion:))
        let method = try XCTUnwrap(class_getInstanceMethod(UIViewController.self, selector))
        let original = method_getImplementation(method)
        let present = unsafeBitCast(original, to: Present.self)
        let recording: @convention(block) (UIViewController, UIViewController, Bool, Completion?) -> Void = {
            if $1 is UIAlertController { record($0) }
            present($0, selector, $1, $2, $3)
        }
        let replacement = imp_implementationWithBlock(recording)
        method_setImplementation(method, replacement)
        return {
            method_setImplementation(method, original)
            // The runtime keeps the block, and the controllers it recorded, until it is removed.
            XCTAssertTrue(imp_removeBlock(replacement))
        }
    }

    func testPresentedSheetUsesLiveCallerEnvironmentAndItsOwnRoot() async throws {
        let probe = SheetControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            probe.state.visible = false
            host.dismiss(animated: false)
            window.isHidden = true
        }
        probe.state.appearance = "Light"
        probe.state.visible = true
        try await eventually { probe.observations > 0 && host.presentedViewController != nil }
        let sheet = try XCTUnwrap(probe.presentedController)
        XCTAssertTrue(host.presentedViewController === sheet)
        XCTAssertFalse(sheet === host)
        XCTAssertTrue(probe.ownersMatch)
        XCTAssertTrue(probe.separateFocus)
        XCTAssertTrue(probe.separateWindow)
        let lightPrimary = probe.observedPrimary

        probe.state.draft = "Retained draft"
        probe.state.appearance = "Dark"
        try await eventually { probe.observedPrimary != lightPrimary && probe.observedDraft == "Retained draft" }
        XCTAssertTrue(probe.presentedController === sheet)
        let observations = probe.observations
        probe.replaceOwners()
        try await eventually { probe.observations > observations && probe.ownersMatch }
        XCTAssertTrue(probe.presentedController === sheet)

        probe.state.guarded = true
        try await eventually { sheet.isModalInPresentation }
        probe.state.guarded = false
        try await eventually { !sheet.isModalInPresentation }
        probe.state.saved = true
        try await eventually { probe.observedSaved }
        XCTAssertTrue(probe.presentedController === sheet)
        XCTAssertEqual(probe.state.dismissals, 0)
    }

    func testAnObsoleteSheetDelegateCannotDismissItsReplacementComposition() async throws {
        let probe = SheetControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            probe.state.visible = false
            host.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }
        probe.state.visible = true
        try await eventually {
            host.presentedViewController?.view.window === window &&
                host.presentedViewController?.transitionCoordinator == nil
        }
        let oldSheet = try XCTUnwrap(host.presentedViewController)
        let oldPresentation = try XCTUnwrap(oldSheet.presentationController)
        let oldDelegate = try XCTUnwrap(oldPresentation.delegate)

        probe.state.visible = false
        try await eventually { host.presentedViewController == nil }
        probe.state.visible = true
        try await eventually {
            host.presentedViewController?.view.window === window &&
                host.presentedViewController?.transitionCoordinator == nil
        }
        let replacement = try XCTUnwrap(host.presentedViewController)
        XCTAssertFalse(replacement === oldSheet)

        oldDelegate.presentationControllerDidDismiss?(oldPresentation)
        probe.state.guarded = true
        try await eventually { replacement.isModalInPresentation || !probe.state.visible }
        XCTAssertTrue(probe.state.visible, "the retired delegate must not close the new composition")
        XCTAssertEqual(probe.state.dismissals, 0)
        XCTAssertTrue(host.presentedViewController === replacement)
        XCTAssertTrue(replacement.isModalInPresentation)

        let currentPresentation = try XCTUnwrap(replacement.presentationController)
        let currentDelegate = try XCTUnwrap(currentPresentation.delegate)
        probe.state.guarded = false
        try await eventually { !replacement.isModalInPresentation }
        host.dismiss(animated: false)
        try await eventually { host.presentedViewController == nil }
        currentDelegate.presentationControllerDidDismiss?(currentPresentation)
        try await eventually { !probe.state.visible }
        XCTAssertFalse(probe.state.visible)
        XCTAssertEqual(probe.state.dismissals, 1)
    }

    func testLargeSheetUsesLocalHorizontalClearance() async throws {
        try await checkHorizontalClearance(steps: false)
    }

    func testPushedItemsUsesLocalHorizontalClearance() async throws {
        try await checkHorizontalClearance(steps: true)
    }

    private func checkHorizontalClearance(steps: Bool) async throws {
        let probe = SheetControllerProbe()
        let host = steps ? probe.createStepController() : probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            host.dismiss(animated: false)
            window.isHidden = true
        }
        if steps {
            probe.openFlow()
            try await eventually {
                guard let nav = host.presentedViewController as? UINavigationController else { return false }
                return nav.view.window != nil && nav.transitionCoordinator == nil
            }
            probe.pushItems()
            probe.flow.draft = "Weekend"
        } else {
            probe.state.draft = "Weekend"
            probe.state.visible = true
        }
        try await eventually {
            guard let page = probe.presentedController else { return false }
            return page.view.window === window && page.transitionCoordinator == nil &&
                probe.contentRight > probe.contentLeft && probe.observedDraft == "Weekend"
        }
        let page = try XCTUnwrap(probe.presentedController)
        func aligned() -> Bool {
            let local = page.view.safeAreaInsets
            return abs(probe.contentLeft - Double(local.left)) <= 1 &&
                abs(probe.contentRight - Double(page.view.bounds.width - local.right)) <= 1 &&
                abs(probe.childLeft - probe.contentLeft) <= 1 && abs(probe.childRight - probe.contentRight) <= 1
        }
        try await eventually { aligned() }
        let bounds = window.bounds
        let image = UIGraphicsImageRenderer(bounds: bounds).image { _ in
            XCTAssertTrue(window.drawHierarchy(in: bounds, afterScreenUpdates: true))
        }
        let attachment = XCTAttachment(image: image)
        attachment.name = steps ? "Pushed Items" : "Large sheet"
        attachment.lifetime = .keepAlways
        add(attachment)
        print("Sheet edges", steps, page.view.bounds, page.view.safeAreaInsets, probe.contentLeft, probe.contentRight)
        page.additionalSafeAreaInsets = UIEdgeInsets(top: 0, left: 18, bottom: 0, right: 34)
        page.view.setNeedsLayout()
        page.view.layoutIfNeeded()
        try await eventually { page.view.safeAreaInsets.left >= 18 && aligned() }
        XCTAssertTrue(page === probe.presentedController)
        XCTAssertTrue(probe.ownersMatch)
        XCTAssertEqual(probe.observedDraft, "Weekend")

        // Keep the feature mounted while its real Compose root shrinks and expands.
        let original = page.view.frame
        let initialRight = probe.contentRight
        let presented = try XCTUnwrap(host.presentedViewController)
        let narrower = original.width - 112
        XCTAssertGreaterThan(narrower, 0)
        for width in [narrower, original.width] {
            var frame = original
            frame.size.width = width
            page.view.frame = frame
            page.view.setNeedsLayout()
            page.view.layoutIfNeeded()
            try await eventually {
                let rightMoved = abs(probe.contentRight - initialRight) > 1
                return abs(page.view.bounds.width - width) <= 1 &&
                    rightMoved == (width == narrower) && aligned()
            }
            XCTAssertTrue(host.presentedViewController === presented)
            XCTAssertTrue(page === probe.presentedController)
            XCTAssertTrue(page.view.window === window)
            XCTAssertTrue(probe.ownersMatch)
            XCTAssertEqual(probe.observedDraft, "Weekend")
            XCTAssertEqual(steps ? probe.flow.draft : probe.state.draft, "Weekend")
        }
    }

    func testSheetContentUsesItsPresentedControllersSafeArea() async throws {
        let probe = SheetControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            probe.state.visible = false
            host.dismiss(animated: false)
            window.isHidden = true
        }
        probe.state.visible = true
        try await eventually { probe.observations > 0 && host.presentedViewController != nil }
        let sheet = try XCTUnwrap(probe.presentedController)
        // Only this presented controller receives these asymmetric insets; copying the host's
        // window environment or ignoring the new root's safe area leaves content underneath them.
        sheet.additionalSafeAreaInsets = UIEdgeInsets(top: 0, left: 30, bottom: 0, right: 90)
        sheet.view.setNeedsLayout()
        sheet.view.layoutIfNeeded()
        try await eventually {
            probe.contentLeft >= Double(sheet.view.safeAreaInsets.left) - 1 &&
            probe.contentRight <= Double(sheet.view.bounds.width - sheet.view.safeAreaInsets.right) + 1
        }
        XCTAssertGreaterThanOrEqual(sheet.view.safeAreaInsets.left, 30)
        XCTAssertGreaterThanOrEqual(sheet.view.safeAreaInsets.right, 90)
        XCTAssertGreaterThan(probe.contentRight, probe.contentLeft)
    }

    func testSheetContentAvoidsThePresentedWindowsKeyboard() async throws {
        let probe = SheetControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            NotificationCenter.default.post(
                name: UIResponder.keyboardWillHideNotification,
                object: nil,
                userInfo: [
                    UIResponder.keyboardFrameEndUserInfoKey: NSValue(cgRect: CGRect(
                        x: 0, y: window.bounds.height, width: window.bounds.width, height: 250
                    )),
                    UIResponder.keyboardAnimationDurationUserInfoKey: 0,
                    UIResponder.keyboardAnimationCurveUserInfoKey: 0,
                    UIResponder.keyboardIsLocalUserInfoKey: true,
                ]
            )
            probe.state.visible = false
            host.dismiss(animated: false)
            window.isHidden = true
        }
        probe.state.visible = true
        try await eventually { probe.observations > 0 && host.presentedViewController != nil }
        let sheet = try XCTUnwrap(probe.presentedController)
        let keyboard = CGRect(x: 0, y: window.bounds.height - 250, width: window.bounds.width, height: 250)
        let topInSheet = sheet.view.convert(keyboard, from: window).minY
        NotificationCenter.default.post(
            name: UIResponder.keyboardWillChangeFrameNotification,
            object: nil,
            userInfo: [
                UIResponder.keyboardFrameEndUserInfoKey: NSValue(cgRect: keyboard),
                UIResponder.keyboardAnimationDurationUserInfoKey: 0,
                UIResponder.keyboardAnimationCurveUserInfoKey: 0,
                UIResponder.keyboardIsLocalUserInfoKey: true,
            ]
        )
        try await eventually { probe.contentBottom > 0 && probe.contentBottom <= Double(topInSheet) + 1 }
        XCTAssertTrue(probe.presentedController === sheet)
        XCTAssertTrue(probe.separateWindow)
    }

    func testNativeMenuOverlayKeepsItsBoxAndWeightedSiblingAndOwnsOneAccessibleButton() async throws {
        let probe = MenuControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        host.view.layoutIfNeeded()
        try await eventually { probe.anchorWidth > 0 && probe.siblingWidth > 0 }
        XCTAssertEqual(probe.anchorWidth, 48, accuracy: 1)
        XCTAssertEqual(probe.siblingWidth, 232, accuracy: 1)
        try await eventually {
            self.descendants(host.view).contains { ($0 as? UIButton)?.showsMenuAsPrimaryAction == true }
        }
        let buttons = descendants(host.view).compactMap { $0 as? UIButton }
            .filter { $0.showsMenuAsPrimaryAction }
        XCTAssertEqual(buttons.count, 1)
        let button = try XCTUnwrap(buttons.first)
        XCTAssertEqual(button.bounds.width, 48, accuracy: 1)
        XCTAssertEqual(button.bounds.height, 48, accuracy: 1)
        XCTAssertTrue(button.isAccessibilityElement)
        XCTAssertEqual(button.accessibilityLabel, "Probe actions")
        XCTAssertEqual(button.menu?.children.count, 1)
    }

    func testAnOpenMenuGoesAwayWhenItsListBecomesEmpty() async throws {
        guard #available(iOS 17.4, *) else { throw XCTSkip("Opening a menu from code requires iOS 17.4") }
        let probe = MenuControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil }
        func menuButton() -> UIButton? {
            descendants(host.view).lazy.compactMap { $0 as? UIButton }.first { $0.showsMenuAsPrimaryAction }
        }
        /// The item's label, drawn by UIKit in the open menu. The page itself has no such text.
        func itemIsShown() -> Bool {
            (window.windowScene?.windows ?? []).flatMap(descendants).contains { ($0 as? UILabel)?.text == "Open" }
        }
        try await eventually { menuButton()?.window != nil && probe.anchorWidth > 0 }
        XCTAssertFalse(itemIsShown())
        let button = try XCTUnwrap(menuButton())
        button.sendActions(for: .touchDown)
        button.performPrimaryAction()
        try await eventually { itemIsShown() }
        // Let the opening animation end, so that the menu is not just about to appear.
        try await Task.sleep(for: .seconds(1))
        XCTAssertTrue(itemIsShown())
        XCTAssertEqual(probe.expandedEvents, ["opened"])

        probe.hasActions = false
        try await eventually { !itemIsShown() && menuButton() == nil }
        XCTAssertEqual(probe.expandedEvents, ["opened", "closed"])
    }

    func testActualSampleHasExactlyOneNativeAccessibleMenuTrigger() async throws {
        let probe = PackagingMenuControllerProbe()
        let host = probe.createController()
        let window = try makeWindow()
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            host.dismiss(animated: false)
            window.isHidden = true
        }
        try await eventually {
            self.descendants(host.view).contains { ($0 as? UIButton)?.showsMenuAsPrimaryAction == true }
        }
        let button = try XCTUnwrap(descendants(host.view).compactMap { $0 as? UIButton }
            .first { $0.showsMenuAsPrimaryAction })
        XCTAssertTrue(button.isAccessibilityElement, "The real sample must expose its native presentation owner")
        guard button.isAccessibilityElement else { return }
        XCTAssertEqual(button.accessibilityLabel, "Native menu")
        let triggers = accessibleElements(in: window).filter { $0.accessibilityLabel == "Native menu" }
        XCTAssertEqual(triggers.count, 1, "Compose must not expose a second, non-presenting action")
        XCTAssertTrue(triggers.first === button)
        XCTAssertNotNil(button.menu, "The exposed action must be the button that presents the real menu")
        XCTAssertTrue(host.view.window === window)
    }

    func testSystemMaterialStepSheetUsesClearBackingAndAdaptsAppearance() async throws {
        guard #available(iOS 17.0, *) else { throw XCTSkip("Window trait overrides require iOS 17") }
        let probe = SheetControllerProbe()
        let host = probe.createStepController()
        let window = try makeWindow()
        window.traitOverrides.userInterfaceStyle = .light
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer {
            host.dismiss(animated: false)
            window.isHidden = true
            window.rootViewController = nil
        }

        probe.flow.systemMaterial = true
        probe.flow.fullScreen = false
        probe.openFlow()
        try await eventually { host.presentedViewController is UINavigationController }
        let nav = try XCTUnwrap(host.presentedViewController as? UINavigationController)
        try await eventually { nav.view.window === window && nav.transitionCoordinator == nil }
        XCTAssertNotNil(nav.sheetPresentationController)
        XCTAssertEqual(nav.view.backgroundColor, .clear)
        XCTAssertFalse(nav.view.isOpaque)
        let stepVC = try XCTUnwrap(nav.topViewController)
        XCTAssertEqual(stepVC.view.backgroundColor, .clear)
        XCTAssertFalse(stepVC.view.isOpaque)
        XCTAssertEqual(stepVC.traitCollection.userInterfaceStyle, .light)
        XCTAssertEqual(stepVC.traitCollection.userInterfaceLevel, .elevated)

        window.traitOverrides.userInterfaceStyle = .dark
        window.layoutIfNeeded()
        try await eventually { stepVC.traitCollection.userInterfaceStyle == .dark }
        XCTAssertTrue(host.presentedViewController === nav, "Appearance change must retain the open glass step sheet")
        XCTAssertEqual(nav.view.backgroundColor, .clear)
        XCTAssertFalse(nav.view.isOpaque)
    }

    private func accessibleElements(in root: NSObject) -> [NSObject] {
        var seen = Set<ObjectIdentifier>()
        func visit(_ object: NSObject) -> [NSObject] {
            guard seen.insert(ObjectIdentifier(object)).inserted else { return [] }
            if object.isAccessibilityElement { return [object] }
            if let children = object.accessibilityElements as? [NSObject] {
                return children.flatMap(visit)
            }
            let count = object.accessibilityElementCount()
            if count > 0 && count < 1_000 {
                return (0..<count).compactMap { object.accessibilityElement(at: $0) as? NSObject }.flatMap(visit)
            }
            return (object as? UIView)?.subviews.flatMap(visit) ?? []
        }
        return visit(root)
    }

    private func descendants(_ view: UIView) -> [UIView] {
        [view] + view.subviews.flatMap(descendants)
    }

    private func eventually(_ predicate: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async throws {
        let deadline = ContinuousClock.now + .seconds(8)
        while !autoreleasepool(invoking: predicate) && ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(20))
        }
        XCTAssertTrue(autoreleasepool(invoking: predicate), "The real presented composition did not publish the expected state", file: file, line: line)
    }

    private func makeWindow() throws -> UIWindow {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        XCTAssertEqual(scenes.count, 1)
        return UIWindow(windowScene: try XCTUnwrap(scenes.first))
    }
}

// Hosted native transition corpus: requires an active UIWindowScene.
import CobraNavigation
import UIKit
import XCTest

@MainActor
final class InteractivePopJourneyTests: XCTestCase {
    func testCancelledAndCompletedNativeInteractivePopsObserveTheirActualReceivingOwner() async throws {
        let scene = try await waitForActiveScene(lookup: foregroundActiveScene)
        let root = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        let interaction = InteractiveDelegate()
        navigation.delegate = interaction
        let identity = CobraNavigationHostIdentity(context: "workspace", mount: "phone", tab: "tasks")
        let rootEntry = CobraNavigationEntry(id: "list", destination: "list", parentID: nil)
        let detail = CobraNavigationEntry(id: "task-a", destination: "detail", parentID: "list")
        var outcomes: [CobraNavigationOutcome] = []
        let host = CobraNavigationHost(
            identity: identity, navigationController: navigation, rootEntry: rootEntry,
            makeController: { _ in UIViewController() }, onOutcome: { outcomes.append($0) }
        )
        let window = UIWindow(windowScene: scene)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        defer { host.retire(); window.isHidden = true; window.rootViewController = nil }
        let push = CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: "list"), operationID: "open"
            ), operation: .push(detail)
        )
        host.execute(push, animated: false)
        try await until("initial push didShow") { outcomes.count == 2 }
        let editor = try XCTUnwrap(navigation.topViewController)
        outcomes.removeAll()

        interaction.begin()
        let firstWillShow = interaction.willShows
        navigation.popViewController(animated: true)
        try await until("first native animator and willShow") {
            interaction.willShows > firstWillShow && interaction.animationsStarted == 1
        }
        try await Task.sleep(nanoseconds: 20_000_000)
        XCTAssertTrue(navigation.transitionCoordinator?.isInteractive == true)
        XCTAssertEqual(outcomes.count, 1, "an in-flight native pop is admitted, not committed")
        guard case .accepted(let cancelled) = outcomes.first else { return XCTFail("Missing admission") }
        XCTAssertEqual(cancelled.source.entryID, "task-a")
        interaction.progress.update(0.35)
        let beforeCancellation = interaction.didShows
        interaction.progress.cancel()
        try await until("cancelled native didShow") {
            interaction.didShows > beforeCancellation && navigation.topViewController === editor
        }
        XCTAssertTrue(navigation.topViewController === editor)
        XCTAssertEqual(outcomes, [.accepted(cancelled), .cancelled(cancelled)])
        XCTAssertTrue(navigation.topViewController === editor)
        XCTAssertEqual(navigation.viewControllers.count, 2)
        XCTAssertEqual(host.visibleEntry?.entryID, "task-a")

        outcomes.removeAll()
        interaction.begin()
        let secondWillShow = interaction.willShows
        navigation.popViewController(animated: true)
        try await until("second native animator and willShow") {
            interaction.willShows > secondWillShow && interaction.animationsStarted == 2
        }
        try await Task.sleep(nanoseconds: 20_000_000)
        XCTAssertTrue(navigation.transitionCoordinator?.isInteractive == true)
        guard case .accepted(let completed) = outcomes.first else { return XCTFail("Missing second admission") }
        XCTAssertEqual(outcomes.count, 1)
        interaction.progress.update(0.75)
        let beforeCompletion = interaction.didShows
        interaction.progress.finish()
        try await until("completed native didShow") {
            interaction.didShows > beforeCompletion && navigation.topViewController === root
        }
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(outcomes, [.accepted(completed), .committed(completed, visible:
            CobraNavigationEntryAddress(host: identity, entryID: "list"))])
        XCTAssertTrue(navigation.topViewController === root)
        XCTAssertEqual(navigation.viewControllers.count, 1)
        XCTAssertEqual(interaction.animations, 2, "the host must preserve the native transition delegate")
    }

    func testForegroundSceneSetupAcceptsImmediateAndDelayedReadiness() async throws {
        var fixtureScene: UIWindowScene?
        try await until("foreground-active scene for the readiness probe") {
            fixtureScene = foregroundActiveScene()
            return fixtureScene != nil
        }
        let expectedScene = try XCTUnwrap(fixtureScene)
        let immediate = try await waitForActiveScene(timeout: .zero) { expectedScene }
        XCTAssertTrue(immediate === expectedScene)

        var publishedScene: UIWindowScene?
        var publisher: Task<Void, Never>?
        defer { publisher?.cancel() }
        let delayed = try await waitForActiveScene {
            if publisher == nil {
                publisher = Task { @MainActor in publishedScene = expectedScene }
            }
            return publishedScene
        }
        XCTAssertTrue(delayed === expectedScene)
    }

    func testForegroundSceneSetupReportsAbsence() async throws {
        do {
            _ = try await waitForActiveScene(timeout: .milliseconds(25)) { nil }
            XCTFail("Setup accepted a missing scene")
        } catch SceneReadinessError.timedOut {
            XCTAssertEqual(SceneReadinessError.timedOut.errorDescription,
                           "No foreground-active UIWindowScene became available for the hosted interactive-pop test.")
        }
    }

    func testForegroundSceneSetupPropagatesCancellation() async throws {
        let waiting = Task {
            _ = try await waitForActiveScene { nil }
        }
        waiting.cancel()
        do {
            try await waiting.value
            XCTFail("Setup ignored task cancellation")
        } catch is CancellationError {}
    }

    private enum SceneReadinessError: LocalizedError {
        case timedOut

        var errorDescription: String? {
            "No foreground-active UIWindowScene became available for the hosted interactive-pop test."
        }
    }

    private func foregroundActiveScene() -> UIWindowScene? {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
    }

    private func waitForActiveScene(
        timeout: Duration = .seconds(8), lookup: () -> UIWindowScene?
    ) async throws -> UIWindowScene {
        let clock = ContinuousClock()
        let deadline = clock.now + timeout
        repeat {
            try Task.checkCancellation()
            if let scene = lookup() { return scene }
            let now = clock.now
            guard now < deadline else { break }
            try await clock.sleep(until: min(now + .milliseconds(20), deadline))
        } while clock.now < deadline

        try Task.checkCancellation()
        throw SceneReadinessError.timedOut
    }

    private func until(_ label: String, _ condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(8)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("Native interactive transition did not reach: \(label)")
        throw NSError(domain: "InteractivePopJourney", code: 1)
    }
}

@MainActor
private final class InteractiveDelegate: NSObject, UINavigationControllerDelegate {
    var progress: UIPercentDrivenInteractiveTransition!
    var animations = 0
    var willShows = 0
    var didShows = 0
    var animationsStarted = 0
    func navigationController(_ navigationController: UINavigationController,
                              didShow viewController: UIViewController, animated: Bool) { didShows += 1 }
    func navigationController(_ navigationController: UINavigationController,
                              willShow viewController: UIViewController, animated: Bool) { willShows += 1 }
    func begin() { progress = UIPercentDrivenInteractiveTransition() }
    func navigationController(_ navigationController: UINavigationController,
                              animationControllerFor operation: UINavigationController.Operation,
                              from fromVC: UIViewController, to toVC: UIViewController)
        -> UIViewControllerAnimatedTransitioning? {
        guard operation == .pop else { return nil }
        animations += 1
        return PopAnimator { [weak self] in self?.animationsStarted += 1 }
    }
    func navigationController(_ navigationController: UINavigationController,
                              interactionControllerFor animationController: UIViewControllerAnimatedTransitioning)
        -> UIViewControllerInteractiveTransitioning? { progress }
}

@MainActor
private final class PopAnimator: NSObject, UIViewControllerAnimatedTransitioning {
    let onStart: () -> Void
    private var animator: UIViewPropertyAnimator?
    init(onStart: @escaping () -> Void) { self.onStart = onStart }
    func transitionDuration(using transitionContext: UIViewControllerContextTransitioning?) -> TimeInterval { 0.25 }
    func animateTransition(using context: UIViewControllerContextTransitioning) {
        interruptibleAnimator(using: context).startAnimation()
    }
    func interruptibleAnimator(using context: UIViewControllerContextTransitioning) -> UIViewImplicitlyAnimating {
        if let animator { return animator }
        let source = context.view(forKey: .from)!
        let target = context.view(forKey: .to)!
        let container = context.containerView
        target.frame = container.bounds
        container.insertSubview(target, belowSubview: source)
        let animator = UIViewPropertyAnimator(duration: transitionDuration(using: context), curve: .linear) {
            source.transform = CGAffineTransform(translationX: container.bounds.width, y: 0)
        }
        animator.addCompletion { _ in
            source.transform = .identity
            context.completeTransition(!context.transitionWasCancelled)
        }
        self.animator = animator
        onStart()
        return animator
    }
}
