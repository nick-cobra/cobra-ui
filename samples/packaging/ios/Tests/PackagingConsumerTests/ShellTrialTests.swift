import PackagingSample
import UIKit
import XCTest
@testable import PackagingApp

@MainActor
final class ShellTrialTests: XCTestCase {
    func testTitleChangeKeepsThePage() async throws {
        try await assertChangeKeepsThePage({ $0.changeTitle() }) { shell in
            let titles = shell.navigationBarLabels
            return titles.contains("Changed plan") && !titles.contains("Weekly plan")
        }
    }

    func testBadgeChangeKeepsThePage() async throws {
        try await assertChangeKeepsThePage({ $0.changeBadge() }) { shell in
            let labels = shell.tabBarLabels
            return labels.contains("4") && !labels.contains("3")
        }
    }

    func testEnabledChangeKeepsThePage() async throws {
        try await assertChangeKeepsThePage({ $0.toggleEnabled() }) { shell in
            shell.actionControl?.isEnabled == false
        }
    }

    func testBusyChangeKeepsThePage() async throws {
        try await assertChangeKeepsThePage({ $0.toggleBusy() }) { shell in
            shell.spinner?.isAnimating == true && shell.spinner?.accessibilityLabel == "Save"
                && shell.spinner?.accessibilityValue == "Saving"
        }
    }

    func testBusyActionReturnsToItsButton() async throws {
        let shell = try await mountShell()
        shell.demo.toggleBusy()
        try await eventually { shell.spinner != nil }
        shell.demo.toggleBusy()
        try await eventually { shell.spinner == nil && shell.actionControl?.isEnabled == true }
        try XCTUnwrap(shell.actionControl).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(shell.demo.saves, 1)
    }

    func testEnabledActionCallsTheCurrentCallbackOnce() async throws {
        let shell = try await mountShell()
        try XCTUnwrap(shell.actionControl).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(shell.demo.saves, 1)

        var replacementCalls = 0
        shell.demo.replaceCallback { replacementCalls += 1 }
        try XCTUnwrap(shell.actionControl).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(replacementCalls, 1, "the callback described last is the one that runs")
        XCTAssertEqual(shell.demo.saves, 1, "the replaced callback must not run")
    }

    func testAReplacedActionGetsItsOwnButton() async throws {
        let shell = try await mountShell()
        let replaced = try XCTUnwrap(shell.keptAction)
        var publishes = 0
        shell.demo.describeAction(id: "publish", label: "Publish") { publishes += 1 }
        try await eventually { shell.actionControl(named: "Publish") != nil }
        try XCTUnwrap(shell.actionControl(named: "Publish")).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(publishes, 1)
        fire(replaced)
        XCTAssertEqual(publishes, 1, "a button kept from the replaced action must not run the new one")
        XCTAssertEqual(shell.demo.saves, 0)
    }

    func testDisabledActionCallsNothing() async throws {
        let shell = try await mountShell()
        let kept = try XCTUnwrap(shell.keptAction)
        shell.demo.toggleEnabled()
        try await eventually { shell.actionControl?.isEnabled == false }
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 0)
        shell.demo.toggleEnabled()
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 1, "the same kept action works again once enabled")
    }

    func testBusyActionCallsNothing() async throws {
        let shell = try await mountShell()
        let kept = try XCTUnwrap(shell.keptAction)
        shell.demo.toggleBusy()
        try await eventually { shell.spinner != nil }
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 0)
        shell.demo.toggleBusy()
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 1, "the same kept action works again once idle")
    }

    func testKeptActionCallsNothingAfterTheShellIsRemoved() async throws {
        let shell = try await mountShell()
        let kept = try XCTUnwrap(shell.keptAction)
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 1, "the kept action is live before removal")
        shell.scene.retire()
        shell.window.rootViewController = nil
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 1)
        shell.demo.changeTitle()
        XCTAssertFalse(shell.navigationBarLabels.contains("Changed plan"), "a removed shell receives no change")
    }

    /// The earlier renderer's page and button stay mounted here, so only the closed connection can stop them.
    func testAClosedConnectionCallsAndReceivesNothing() async throws {
        let shell = try await mountShell()
        let kept = try XCTUnwrap(shell.keptAction)
        let tab = try XCTUnwrap(shell.demo.shell.description_.tabs.first)
        let action = try XCTUnwrap(tab.action).state.id
        var changes = 0
        let later = shell.demo.shell.connect(onChange: { changes += 1 }, onScroll: { _, _, _ in })
        fire(kept)
        XCTAssertEqual(shell.demo.saves, 0, "a later connection closes the earlier one")
        shell.demo.changeTitle()
        XCTAssertEqual(changes, 1)
        XCTAssertFalse(shell.navigationBarLabels.contains("Changed plan"), "a closed connection receives no change")
        later.invoke(tabId: tab.id, actionId: action)
        XCTAssertEqual(shell.demo.saves, 1)

        later.close()
        later.invoke(tabId: tab.id, actionId: action)
        shell.demo.changeBadge()
        XCTAssertEqual(shell.demo.saves, 1)
        XCTAssertEqual(changes, 1)
    }

    func testTheNativeScrollPositionFollowsThePageWithoutMovingIt() async throws {
        let shell = try await mountShell()
        let page = try XCTUnwrap(shell.page)
        let scrollView = try XCTUnwrap(page.view.superview as? UIScrollView)
        let frame = page.view.convert(page.view.bounds, to: shell.window)
        XCTAssertEqual(scrollView.contentOffset.y, -scrollView.adjustedContentInset.top, accuracy: 0.5)
        try await scroll(shell)
        let expected = CGFloat(shell.demo.pageScroll) / shell.window.screen.scale - scrollView.adjustedContentInset.top
        XCTAssertEqual(scrollView.contentOffset.y, expected, accuracy: 0.5)
        for frame in [frame, page.view.convert(page.view.bounds, to: shell.window)] {
            XCTAssertEqual(frame.minY, 0, accuracy: 0.01, "the page reaches behind the navigation bar")
            XCTAssertEqual(frame.maxY, shell.window.bounds.maxY, accuracy: 0.01, "the page reaches behind the tab bar")
        }
    }

    func testThePageStaysBehindBothBarsWhileTyping() async throws {
        let shell = try await mountShell()
        let page = try XCTUnwrap(shell.page)
        try await type("Typed note", in: shell)
        // SwiftUI lays the tab out again a few frames after the field takes focus.
        try await Task.sleep(for: .milliseconds(500))
        let frame = page.view.convert(page.view.bounds, to: shell.window)
        XCTAssertEqual(frame.minY, 0, accuracy: 0.01, "the page reaches behind the navigation bar")
        XCTAssertEqual(frame.maxY, shell.window.bounds.maxY, accuracy: 0.01, "the page reaches behind the tab bar")
    }

    func testARetiredShellReleasesItsNativePages() async throws {
        let demo = ShellTrialDemo(solidBackground: false)
        weak var weakController: UIViewController?
        weak var weakPage: UIViewController?
        do {
            var shell: MountedShell? = try await mountShell(demo)
            weakController = shell?.scene.controller
            weakPage = shell?.page
            shell?.scene.retire()
            shell?.unmount()
            shell = nil
        }
        let deadline = ContinuousClock.now + .seconds(8)
        while autoreleasepool(invoking: { weakController != nil || weakPage != nil }), ContinuousClock.now < deadline {
            SampleRuntimeProbeKt.collectSampleGarbage()
            try await Task.sleep(for: .milliseconds(20))
        }
        XCTAssertNil(autoreleasepool { weakController })
        XCTAssertNil(autoreleasepool { weakPage })
        demo.changeTitle()
        XCTAssertEqual(demo.shell.description_.tabs.first?.title, "Changed plan", "the description outlives its renderer")
    }

    private func assertChangeKeepsThePage(
        _ change: (ShellTrialDemo) -> Void, shows: (MountedShell) -> Bool,
        file: StaticString = #filePath, line: UInt = #line
    ) async throws {
        let shell = try await mountShell()
        let page = try XCTUnwrap(shell.page)
        try await type("Typed note", in: shell)
        try await scroll(shell)
        let offset = shell.demo.pageScroll
        XCTAssertFalse(shows(shell), "the value must not be shown before the change", file: file, line: line)

        change(shell.demo)
        try await eventually(file: file, line: line) { shows(shell) }
        // A page that was rebuilt would report its new, empty state within these frames.
        try await Task.sleep(for: .milliseconds(300))

        XCTAssertTrue(shell.page === page, file: file, line: line)
        XCTAssertTrue(page.viewIfLoaded?.window === shell.window, file: file, line: line)
        XCTAssertEqual(shell.demo.pageText, "Typed note", file: file, line: line)
        XCTAssertEqual(shell.demo.pageScroll, offset, file: file, line: line)
    }

    private func type(_ text: String, in shell: MountedShell) async throws {
        try await eventually { shell.element("Session note") != nil }
        _ = shell.element("Session note")?.accessibilityActivate()
        try await eventually { shell.keyInput != nil }
        shell.keyInput?.insertText(text)
        try await eventually { shell.demo.pageText == text }
    }

    private func scroll(_ shell: MountedShell) async throws {
        XCTAssertEqual(shell.demo.pageScroll, 0)
        let row = try XCTUnwrap(shell.element("Save calls: 0"))
        XCTAssertTrue(row.accessibilityScroll(.down) || row.accessibilityScroll(.up))
        // The action scrolls by the height of the page. An offset that merely pauses can still be on its way there.
        let pageHeight = try XCTUnwrap(shell.page).view.bounds.height * shell.window.screen.scale
        try await eventually { shell.demo.pageScroll == Int32(pageHeight.rounded()) }
    }

    /// Runs a native action as its control would, without the control's own enabled check.
    private func fire(_ action: UIAction) { UIControl().sendAction(action) }

    private func mountShell(_ demo: ShellTrialDemo? = nil) async throws -> MountedShell {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        let shell = MountedShell(scene: demo.map(ShellTrialScene.init(demo:)) ?? ShellTrialScene(), window: window)
        window.rootViewController = shell.scene.controller
        window.makeKeyAndVisible()
        addTeardownBlock { @MainActor [weak shell] in shell?.unmount() }
        try await eventually { shell.actionControl != nil && shell.element("Session note") != nil }
        return shell
    }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = ContinuousClock.now + .seconds(8)
        while !autoreleasepool(invoking: predicate), ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(20))
        }
        XCTAssertTrue(autoreleasepool(invoking: predicate), "The shell did not reach the expected state", file: file, line: line)
    }
}

@MainActor
private final class MountedShell {
    let scene: ShellTrialScene
    let window: UIWindow
    var demo: ShellTrialDemo { scene.demo }

    init(scene: ShellTrialScene, window: UIWindow) {
        self.scene = scene
        self.window = window
    }

    func unmount() {
        window.isHidden = true
        window.rootViewController = nil
    }

    // SwiftUI mounts the tabs after the window appears, so each lookup can find nothing at first.
    // Its tab controller leaves `viewControllers` empty on iOS 27, so the lookup uses `children`.
    var tabs: UITabBarController? { first(in: scene.controller) }
    var navigation: UINavigationController? { (tabs?.children.first).flatMap { first(in: $0) } }
    var root: UIViewController? { navigation?.viewControllers.first }
    /// The Compose controller, which `root` contains.
    var page: UIViewController? { root?.children.first }
    var tabBarLabels: [String] { labels(in: tabs?.tabBar) }
    var navigationBarLabels: [String] { labels(in: navigation?.navigationBar) }
    var keptAction: UIAction? { root?.navigationItem.rightBarButtonItem?.primaryAction }
    var actionControl: UIControl? { actionControl(named: "Save") }
    var spinner: UIActivityIndicatorView? {
        descendants(navigation?.navigationBar).compactMap { $0 as? UIActivityIndicatorView }.first
    }
    var keyInput: UIKeyInput? { descendants(window).first { $0.isFirstResponder } as? UIKeyInput }

    func actionControl(named label: String) -> UIControl? {
        descendants(navigation?.navigationBar).compactMap { $0 as? UIControl }
            .first { labels(in: $0).contains(label) }
    }

    func element(_ label: String) -> NSObject? {
        (page.map { elements($0.view) } ?? []).first { ($0.accessibilityLabel ?? "").contains(label) }
    }

    private func first<T: UIViewController>(in root: UIViewController) -> T? {
        (root as? T) ?? root.children.lazy.compactMap { self.first(in: $0) }.first
    }

    private func labels(in view: UIView?) -> [String] {
        descendants(view).compactMap { ($0 as? UILabel)?.text }
    }

    private func descendants(_ view: UIView?) -> [UIView] {
        view.map { [$0] + $0.subviews.flatMap(descendants) } ?? []
    }

    private func elements(_ root: NSObject) -> [NSObject] {
        if root.isAccessibilityElement { return [root] }
        if let children = root.accessibilityElements as? [NSObject] { return children.flatMap(elements) }
        return (root as? UIView)?.subviews.flatMap(elements) ?? []
    }
}
