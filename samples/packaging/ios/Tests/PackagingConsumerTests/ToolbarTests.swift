import CobraNavigation
import PackagingSample
import SwiftUI
import UIKit
import XCTest

extension CobraToolbarAction: @retroactive CobraStackToolbarAction {}
extension CobraToolbar: @retroactive CobraStackToolbar {}

/// Real Kotlin `CobraPage` + `CobraToolbar` mounted in `CobraTabStacks` (AC1, AC2, AC4, AC5).
@MainActor
final class ToolbarTests: XCTestCase {
    private var window: UIWindow!

    override func tearDown() async throws {
        window?.isHidden = true
        window?.rootViewController = nil
        window = nil
    }

    /// AC1: one button, two buttons (known SF Symbol + text, ordered as listed), unknown symbol falls back to label, tap runs once.
    func testOneAndTwoButtonsSymbolsFallbackOrderAndSingleTap() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)

        // One button initially: read directly from the mounted UINavigationBar's top item.
        mounted.navigation.navigationBar.layoutIfNeeded()
        let initialTopItem = try XCTUnwrap(mounted.navigation.navigationBar.topItem)
        let initialItems = try XCTUnwrap(initialTopItem.rightBarButtonItems)
        XCTAssertEqual(initialItems.count, 1)
        let saveItem = initialItems[0]
        XCTAssertNil(saveItem.image)
        XCTAssertEqual(saveItem.title, "Save")
        XCTAssertTrue(mounted.navigationBarLabels.contains("Save"))
        try fire(saveItem)
        XCTAssertEqual(demo.saveTaps, 1)

        // Two buttons: Share (known SF Symbol) then Save (unknown symbol -> falls back to label).
        demo.showTwoActions(unknownSaveSymbol: true)
        try await eventually {
            mounted.navigation.navigationBar.layoutIfNeeded()
            return mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.count == 2
        }
        let twoItems = try XCTUnwrap(mounted.navigation.navigationBar.topItem?.rightBarButtonItems)
        // rightBarButtonItems[0] is trailing-most ("Save"); index 1 is leading of it ("Share").
        XCTAssertTrue(twoItems[0] === saveItem, "keeping id 'save' keeps the same UIBarButtonItem")
        let shareItem = twoItems[1]
        XCTAssertNotNil(shareItem.image, "known SF Symbol shows its symbol")
        XCTAssertNil(shareItem.title)
        XCTAssertEqual(shareItem.accessibilityLabel, "Share")
        XCTAssertNil(saveItem.image, "unknown SF Symbol falls back to text label")
        XCTAssertEqual(saveItem.title, "Save")

        try fire(shareItem)
        try fire(saveItem)
        XCTAssertEqual(demo.shareTaps, 1)
        XCTAssertEqual(demo.saveTaps, 2)
    }

    /// AC2: changing title, label, enabled, busy, and callback-only onClick updates the bar while keeping controller identity and live typed Compose text.
    func testAllFiveUpdatesKeepControllerAndTypedComposeText() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)
        let initialHost = try XCTUnwrap(mounted.navigation.topViewController)
        let initialContent = mounted.contentController
        let initialItem = try XCTUnwrap(mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first)

        // Type into the mounted Compose OutlinedTextField.
        try await type("Typed note", in: mounted, expecting: { demo.noteText == "Typed note" })

        // 1. Title change.
        demo.renameTitle(nextTitle: "Apple cake")
        try await eventually {
            mounted.navigation.navigationBar.topItem?.title == "Apple cake"
                && mounted.navigationBarLabels.contains("Apple cake")
        }

        // 2. Label change.
        updateSave(demo, label: "Publish")
        try await eventually {
            mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first?.title == "Publish"
        }

        // 3. Enabled change.
        updateSave(demo, label: "Publish", enabled: false)
        try await eventually {
            mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first?.isEnabled == false
        }

        // 4. Busy change (spinner + accessibility) and restore idle WITH THE ORIGINAL CALLBACK.
        updateSave(demo, label: "Publish", enabled: false, busy: true, busyLabel: "Publishing")
        try await eventually {
            guard let customView = mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first?.customView else { return false }
            return customView.subviews.compactMap { $0 as? UIActivityIndicatorView }.first?.isAnimating == true
        }
        updateSave(demo, label: "Publish", enabled: true, busy: false, busyLabel: "Publishing", useReplacementCallback: false)
        try await eventually {
            let item = mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first
            return item?.customView == nil && item?.isEnabled == true
        }
        let idleItem = try XCTUnwrap(mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first)
        XCTAssertTrue(idleItem === initialItem)
        try fire(idleItem)
        XCTAssertEqual(demo.saveTaps, 1, "original callback runs once in restored idle state")
        XCTAssertEqual(demo.replacementTaps, 0)

        // 5. Callback-only change: keep label, enabled, busy, and busyLabel identical; replace only onClick.
        updateSave(demo, label: "Publish", enabled: true, busy: false, busyLabel: "Publishing", useReplacementCallback: true)
        let afterCallbackSwap = try XCTUnwrap(mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first)
        XCTAssertTrue(afterCallbackSwap === initialItem, "callback-only update keeps the same UIBarButtonItem")
        try fire(afterCallbackSwap)
        XCTAssertEqual(demo.replacementTaps, 1, "replacement callback runs once")
        XCTAssertEqual(demo.saveTaps, 1, "original callback must not run after callback-only swap")

        // Give Compose a moment; resolve the live page, content controller, and mounted field through the live stack.
        try await Task.sleep(for: .milliseconds(250))
        let liveHost = try XCTUnwrap(mounted.navigation.topViewController)
        XCTAssertTrue(liveHost === initialHost, "live navigation stack must keep the same page host")
        let liveContent = try XCTUnwrap(liveHost.children.first { $0 === initialContent })
        XCTAssertTrue(liveContent === initialContent, "content controller must stay the same object")
        XCTAssertTrue(liveContent.viewIfLoaded?.window === mounted.window)
        XCTAssertTrue(mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first === initialItem, "button identity stays")

        let liveField = try XCTUnwrap(findAccessibilityElement(named: "Recipe note", in: liveContent.view))
        XCTAssertEqual(liveField.accessibilityValue as? String, "Typed note", "mounted Compose field must preserve typed text")
    }

    /// AC4: disabled, busy, removed, covered-by-push, hidden-tab, closing, and closed-page actions run nothing even when a kept UIAction is fired directly.
    func testDisabledBusyRemovedCoveredHiddenTabAndClosedActionsRunNothing() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)
        let item = try XCTUnwrap(mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first)
        let keptAction = try XCTUnwrap(item.primaryAction)

        // Disabled.
        updateSave(demo, enabled: false)
        UIControl().sendAction(keptAction)
        XCTAssertEqual(demo.saveTaps, 0, "disabled action runs nothing")

        // Busy.
        updateSave(demo, enabled: true, busy: true, busyLabel: "Saving")
        UIControl().sendAction(keptAction)
        XCTAssertEqual(demo.saveTaps, 0, "busy action runs nothing")

        // Removed (and even if re-added later, the old kept action still runs nothing).
        demo.clearActions()
        UIControl().sendAction(keptAction)
        XCTAssertEqual(demo.saveTaps, 0, "removed action runs nothing")
        updateSave(demo, enabled: true, busy: false)
        UIControl().sendAction(keptAction)
        XCTAssertEqual(demo.saveTaps, 0, "old kept action from removed slot must still run nothing after re-add")

        // Fresh action works while visible.
        let freshItem = try XCTUnwrap(mounted.navigation.navigationBar.topItem?.rightBarButtonItems?.first)
        let freshAction = try XCTUnwrap(freshItem.primaryAction)
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 1)

        // Covered by another pushed page on the same stack: retained action runs nothing.
        mounted.openDetail()
        try await eventually {
            mounted.navigation.viewControllers.count == 3 && mounted.navigation.transitionCoordinator == nil
        }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 1, "covered page action runs nothing after push")

        // Close covering page: editor is visible again and runs once.
        mounted.closeDetail()
        try await eventually {
            mounted.navigation.viewControllers.count == 2 && mounted.navigation.transitionCoordinator == nil
                && mounted.contentController.viewIfLoaded?.window === mounted.window
        }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 2)

        // Switch to the second tab: retained action from the hidden tab runs nothing.
        try await selectTab(1, in: mounted)
        try await eventually { mounted.contentController.viewIfLoaded?.window == nil }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 2, "hidden tab action runs nothing after switching tabs")

        // Return to the first tab: visible again and runs once.
        try await selectTab(0, in: mounted)
        try await eventually { mounted.contentController.viewIfLoaded?.window === mounted.window }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 3)

        // Closing and closed page: confirm pop transition is active mid-pop, blocking BOTH the outgoing editor action
        // and the revealed root page's action during the transition; once complete, editor stays blocked and root works.
        let rootHost = try XCTUnwrap(mounted.navigation.viewControllers.first)
        let rootAction = try XCTUnwrap(rootHost.navigationItem.rightBarButtonItems?.first?.primaryAction)
        mounted.closeEditor()
        XCTAssertEqual(mounted.navigation.viewControllers.count, 1, "pop removes editor from stack synchronously")
        XCTAssertNotNil(mounted.navigation.transitionCoordinator, "pop transition must still be active when firing mid-pop actions")
        UIControl().sendAction(freshAction)
        UIControl().sendAction(rootAction)
        XCTAssertEqual(demo.saveTaps, 3, "closing page action runs nothing mid-pop")
        XCTAssertEqual(mounted.rootTaps(), 0, "revealed topmost page action runs nothing while pop transition is active")
        try await eventually { mounted.navigation.transitionCoordinator == nil }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 3, "closed page action runs nothing after pop completes")
        UIControl().sendAction(rootAction)
        XCTAssertEqual(mounted.rootTaps(), 1, "revealed page action runs once after pop transition completes")
    }

    /// AC5: single accessibility ownership in idle, disabled, busy, and restored states without duplicating item and customView elements.
    func testAccessibilityLabelValueAndTraitsForIdleDisabledSymbolAndBusy() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)
        let bar = mounted.navigation.navigationBar

        // Idle: two buttons (symbol + text), each exposed solely by its UIBarButtonItem (zero customView accessibility duplicates).
        demo.showTwoActions(unknownSaveSymbol: false)
        try await eventually {
            bar.layoutIfNeeded()
            return bar.topItem?.rightBarButtonItems?.count == 2
        }
        let items = try XCTUnwrap(bar.topItem?.rightBarButtonItems)
        let saveItem = items[0]
        let shareItem = items[1]

        XCTAssertEqual(accessibleBarItems(labeled: "Share", in: bar).count, 1)
        XCTAssertNil(shareItem.customView)
        XCTAssertNil(shareItem.accessibilityValue)
        XCTAssertFalse(shareItem.accessibilityTraits.contains(.notEnabled))
        XCTAssertTrue(mountedCustomAccessibilityElements(labeled: "Share", in: bar).isEmpty)

        XCTAssertEqual(accessibleBarItems(labeled: "Save", in: bar).count, 1)
        XCTAssertNil(saveItem.customView)
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertFalse(saveItem.accessibilityTraits.contains(.notEnabled))
        XCTAssertTrue(mountedCustomAccessibilityElements(labeled: "Save", in: bar).isEmpty)

        // Disabled: single bar item owner marked unavailable with no busy value.
        updateSave(demo, label: "Save", enabled: false, busy: false, busyLabel: "Saving")
        try await eventually {
            bar.layoutIfNeeded()
            return saveItem.accessibilityTraits.contains(.notEnabled)
        }
        XCTAssertEqual(accessibleBarItems(labeled: "Save", in: bar).count, 1)
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertTrue(saveItem.accessibilityTraits.contains(.notEnabled))
        XCTAssertFalse(saveItem.isEnabled)
        XCTAssertTrue(mountedCustomAccessibilityElements(labeled: "Save", in: bar).isEmpty)

        // Busy: mounted UINavigationBar accessibility tree (excluding bar-item metadata) exposes ONLY busyView;
        // UIBarButtonItem itself is not an accessibility element and inner spinner is hidden from accessibility.
        updateSave(demo, label: "Save", enabled: false, busy: true, busyLabel: "Saving")
        try await eventually {
            bar.layoutIfNeeded()
            let mountedElements = self.mountedCustomAccessibilityElements(labeled: "Save", in: bar)
            return mountedElements.count == 1 && (mountedElements[0].accessibilityValue as? String) == "Saving"
        }
        let busyView = try XCTUnwrap(saveItem.customView)
        let spinner = try XCTUnwrap(busyView.subviews.compactMap { $0 as? UIActivityIndicatorView }.first)
        XCTAssertTrue(spinner.isAnimating)
        XCTAssertFalse(spinner.isAccessibilityElement)
        XCTAssertTrue(spinner.accessibilityElementsHidden)
        XCTAssertTrue(accessibleBarItems(labeled: "Save", in: bar).isEmpty, "item must relinquish accessibility while busy")
        let mountedBusyElements = mountedCustomAccessibilityElements(labeled: "Save", in: bar)
        XCTAssertEqual(mountedBusyElements.count, 1, "mounted navigation bar tree must expose exactly one busy element for Save")
        XCTAssertTrue(mountedBusyElements[0] === busyView)
        XCTAssertTrue(busyView.isDescendant(of: bar))
        XCTAssertEqual(mountedBusyElements[0].accessibilityLabel, "Save")
        XCTAssertEqual(mountedBusyElements[0].accessibilityValue as? String, "Saving")
        XCTAssertTrue(mountedBusyElements[0].accessibilityTraits.contains(.notEnabled))
        XCTAssertFalse(saveItem.isEnabled)

        // Restored to idle: busyView removed from mounted bar tree, item regains sole accessibility ownership.
        updateSave(demo, label: "Save", enabled: true, busy: false, busyLabel: "Saving")
        try await eventually {
            bar.layoutIfNeeded()
            return saveItem.customView == nil && self.mountedCustomAccessibilityElements(labeled: "Save", in: bar).isEmpty
        }
        XCTAssertEqual(accessibleBarItems(labeled: "Save", in: bar).count, 1)
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertFalse(saveItem.accessibilityTraits.contains(.notEnabled))
        XCTAssertTrue(saveItem.isEnabled)
        XCTAssertFalse(busyView.isAccessibilityElement)
    }

    // MARK: - Helpers

    @MainActor
    private struct MountedToolbar {
        let window: UIWindow
        let navigation: UINavigationController
        let contentController: UIViewController
        let closeEditor: () -> Void
        let openDetail: () -> Void
        let closeDetail: () -> Void
        let rootTaps: () -> Int

        var navigationBarLabels: [String] {
            labels(in: navigation.navigationBar)
        }

        private func labels(in view: UIView) -> [String] {
            var out: [String] = []
            if let label = view as? UILabel, let text = label.text, !text.isEmpty { out.append(text) }
            for child in view.subviews { out.append(contentsOf: labels(in: child)) }
            return out
        }
    }

    private func mount(demo: ToolbarBridgeDemo) async throws -> MountedToolbar {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = UIWindow(windowScene: try XCTUnwrap(scenes.first))
        self.window = window

        var rootStack: CobraTabStacks.Stack?
        var editorStack: CobraTabStacks.Stack?
        var detailStack: CobraTabStacks.Stack?
        var editorContent: UIViewController?
        var rootTapCount = 0
        let rootToolbar = CobraToolbar(
            title: "Recipes",
            actions: [
                CobraToolbarAction(
                    id: "add",
                    label: "Add",
                    systemImage: "plus",
                    enabled: true,
                    busy: false,
                    busyLabel: nil,
                    onClick: { rootTapCount += 1 }
                ),
            ]
        )

        let view = CobraTabStacks(tabs: [
            CobraTabDescriptor(id: "recipes", title: "Recipes", systemImage: "book"),
            CobraTabDescriptor(id: "settings", title: "Settings", systemImage: "gearshape"),
        ]) { destination, stack in
            switch destination {
            case "recipes":
                rootStack = stack
                return CobraStackPage(toolbar: rootToolbar, controller: UIViewController())
            case "settings":
                return CobraStackPage(title: "Settings", controller: UIViewController())
            case "detail":
                detailStack = stack
                return CobraStackPage(title: "Detail", controller: UIViewController())
            default:
                editorStack = stack
                let page = demo.makeEditorPage(close: stack.close)
                editorContent = page.controller
                return CobraStackPage(
                    toolbar: page.toolbar,
                    controller: page.controller,
                    mayClose: page.mayClose,
                    askToClose: page.askToClose
                )
            }
        }

        window.rootViewController = UIHostingController(rootView: view)
        window.makeKeyAndVisible()
        try await eventually { rootStack != nil }
        rootStack?.open("editor")
        try await eventually {
            guard let content = editorContent, let nav = content.navigationController else { return false }
            return nav.viewControllers.count == 2 && nav.transitionCoordinator == nil && content.viewIfLoaded?.window === window
        }
        let content = try XCTUnwrap(editorContent)
        let host = try XCTUnwrap(content.parent)
        let nav = try XCTUnwrap(host.navigationController)
        let close = try XCTUnwrap(editorStack?.close)
        let openDetail: () -> Void = { editorStack?.open("detail") }
        let closeDetail: () -> Void = { detailStack?.close() }
        return MountedToolbar(
            window: window,
            navigation: nav,
            contentController: content,
            closeEditor: close,
            openDetail: openDetail,
            closeDetail: closeDetail,
            rootTaps: { rootTapCount }
        )
    }

    private func selectTab(_ index: Int, in mounted: MountedToolbar) async throws {
        let tabs = try XCTUnwrap(tabController(in: mounted.window.rootViewController))
        tabs.selectedIndex = index
        tabs.delegate?.tabBarController?(tabs, didSelect: try XCTUnwrap(tabs.selectedViewController))
    }

    private func tabController(in controller: UIViewController?) -> UITabBarController? {
        guard let controller else { return nil }
        return controller as? UITabBarController ?? controller.children.lazy.compactMap { self.tabController(in: $0) }.first
    }

    private func updateSave(
        _ demo: ToolbarBridgeDemo,
        label: String = "Save",
        systemImage: String? = nil,
        enabled: Bool = true,
        busy: Bool = false,
        busyLabel: String? = "Saving",
        useReplacementCallback: Bool = false
    ) {
        demo.updateSave(
            label: label,
            systemImage: systemImage,
            enabled: enabled,
            busy: busy,
            busyLabel: busyLabel,
            useReplacementCallback: useReplacementCallback
        )
    }

    private func fire(_ item: UIBarButtonItem) throws {
        let action = try XCTUnwrap(item.primaryAction)
        UIControl().sendAction(action)
    }

    private func type(_ text: String, in mounted: MountedToolbar, expecting: () -> Bool) async throws {
        try await eventually { self.findAccessibilityElement(named: "Recipe note", in: mounted.contentController.view) != nil }
        _ = findAccessibilityElement(named: "Recipe note", in: mounted.contentController.view)?.accessibilityActivate()
        try await eventually { self.findKeyInput(in: mounted.window) != nil }
        findKeyInput(in: mounted.window)?.insertText(text)
        try await eventually(expecting)
    }

    private func accessibleBarItems(labeled label: String, in bar: UINavigationBar) -> [UIBarButtonItem] {
        (bar.topItem?.rightBarButtonItems ?? []).filter { $0.isAccessibilityElement && $0.accessibilityLabel == label }
    }

    private func mountedCustomAccessibilityElements(labeled label: String, in bar: UINavigationBar) -> [NSObject] {
        let customViews = (bar.topItem?.rightBarButtonItems ?? [])
            .compactMap(\.customView)
            .filter { $0.isDescendant(of: bar) }
        return customViews
            .flatMap(accessibilityElementsTree)
            .filter { $0.accessibilityLabel == label }
    }

    private func findAccessibilityElement(named name: String, in root: UIView) -> NSObject? {
        accessibilityElementsTree(root).first { ($0.accessibilityLabel ?? "").contains(name) }
    }

    private func accessibilityElementsTree(_ root: NSObject) -> [NSObject] {
        if let view = root as? UIView, view.isHidden || view.alpha <= 0 || view.accessibilityElementsHidden { return [] }
        if root.isAccessibilityElement { return [root] }
        if let children = root.accessibilityElements as? [NSObject] {
            return children.flatMap(accessibilityElementsTree)
        }
        let indexedCount = root.accessibilityElementCount()
        if indexedCount != NSNotFound && indexedCount > 0 {
            return (0..<indexedCount).compactMap { root.accessibilityElement(at: $0) as? NSObject }.flatMap(accessibilityElementsTree)
        }
        return (root as? UIView)?.subviews.flatMap(accessibilityElementsTree) ?? []
    }

    private func findKeyInput(in view: UIView) -> UIKeyInput? {
        if view.isFirstResponder, let input = view as? UIKeyInput { return input }
        for child in view.subviews {
            if let found = findKeyInput(in: child) { return found }
        }
        return nil
    }

    private func eventually(
        file: StaticString = #filePath, line: UInt = #line, _ predicate: () -> Bool
    ) async throws {
        let deadline = DispatchTime.now() + .seconds(8)
        while !autoreleasepool(invoking: predicate), DispatchTime.now() < deadline {
            try await Task.sleep(for: .milliseconds(20))
        }
        XCTAssertTrue(autoreleasepool(invoking: predicate), "Timed out waiting for toolbar state", file: file, line: line)
    }
}
