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

        // One button initially: text "Save".
        let initialItems = try XCTUnwrap(mounted.pageHost.navigationItem.rightBarButtonItems)
        XCTAssertEqual(initialItems.count, 1)
        let saveItem = initialItems[0]
        XCTAssertNil(saveItem.image)
        XCTAssertEqual(saveItem.title, "Save")
        try fire(saveItem)
        XCTAssertEqual(demo.saveTaps, 1)

        // Two buttons: Share (known SF Symbol) then Save (unknown symbol -> falls back to label).
        demo.showTwoActions(unknownSaveSymbol: true)
        try await eventually { mounted.pageHost.navigationItem.rightBarButtonItems?.count == 2 }
        let twoItems = try XCTUnwrap(mounted.pageHost.navigationItem.rightBarButtonItems)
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

    /// AC2: changing title, label, enabled, busy, and onClick updates the bar while keeping controller identity and typed Compose text.
    func testAllFiveUpdatesKeepControllerAndTypedComposeText() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)
        let initialContent = mounted.contentController
        let initialItem = try XCTUnwrap(mounted.pageHost.navigationItem.rightBarButtonItems?.first)

        // Type into the mounted Compose OutlinedTextField.
        try await type("Typed note", in: mounted, expecting: { demo.noteText == "Typed note" })

        // 1. Title change.
        demo.renameTitle(nextTitle: "Apple cake")
        try await eventually { mounted.pageHost.title == "Apple cake" && mounted.navigationBarLabels.contains("Apple cake") }

        // 2. Label change.
        updateSave(demo, label: "Publish")
        try await eventually { initialItem.title == "Publish" }

        // 3. Enabled change.
        updateSave(demo, label: "Publish", enabled: false)
        try await eventually { !initialItem.isEnabled }

        // 4. Busy change (spinner + accessibility) and back to idle.
        updateSave(demo, label: "Publish", enabled: false, busy: true, busyLabel: "Publishing")
        try await eventually { (initialItem.customView as? UIActivityIndicatorView)?.isAnimating == true }
        updateSave(demo, label: "Publish", enabled: true, busy: false, busyLabel: "Publishing", useReplacementCallback: true)
        try await eventually { initialItem.customView == nil && initialItem.isEnabled }

        // 5. onClick replacement.
        try fire(initialItem)
        XCTAssertEqual(demo.replacementTaps, 1)
        XCTAssertEqual(demo.saveTaps, 0, "replaced callback must not run")

        // Give Compose a moment; a rebuilt page would clear its text state.
        try await Task.sleep(for: .milliseconds(250))
        XCTAssertTrue(mounted.currentContentController === initialContent, "content controller must stay the same object")
        XCTAssertTrue(initialContent.viewIfLoaded?.window === mounted.window)
        XCTAssertTrue(mounted.pageHost.navigationItem.rightBarButtonItems?.first === initialItem, "button identity stays")
        XCTAssertEqual(demo.noteText, "Typed note", "typed Compose text must survive all five bar updates")
    }

    /// AC4: disabled, busy, removed, and closed-page actions run nothing even when a kept UIAction is fired directly.
    func testDisabledBusyRemovedAndClosedActionsRunNothing() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)
        let item = try XCTUnwrap(mounted.pageHost.navigationItem.rightBarButtonItems?.first)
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

        // Fresh action works while open, then runs nothing after the page closes.
        let freshItem = try XCTUnwrap(mounted.pageHost.navigationItem.rightBarButtonItems?.first)
        let freshAction = try XCTUnwrap(freshItem.primaryAction)
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 1)

        mounted.closeEditor()
        try await eventually { mounted.navigation.viewControllers.count == 1 }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 1, "closing page action runs nothing even mid-pop")
        try await eventually { mounted.navigation.transitionCoordinator == nil }
        UIControl().sendAction(freshAction)
        XCTAssertEqual(demo.saveTaps, 1, "closed page action runs nothing")
    }

    /// AC5: each button is one accessibility element with its label; while busy it has busyLabel as value and .notEnabled trait.
    func testAccessibilityLabelValueAndTraitsForIdleDisabledSymbolAndBusy() async throws {
        let demo = ToolbarBridgeDemo()
        let mounted = try await mount(demo: demo)

        // Two buttons: symbol + text.
        demo.showTwoActions(unknownSaveSymbol: false)
        let items = try XCTUnwrap(mounted.pageHost.navigationItem.rightBarButtonItems)
        let saveItem = items[0]
        let shareItem = items[1]

        XCTAssertTrue(shareItem.isAccessibilityElement)
        XCTAssertEqual(shareItem.accessibilityLabel, "Share")
        XCTAssertNil(shareItem.accessibilityValue)
        XCTAssertFalse(shareItem.accessibilityTraits.contains(.notEnabled))

        XCTAssertTrue(saveItem.isAccessibilityElement)
        XCTAssertEqual(saveItem.accessibilityLabel, "Save")
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertFalse(saveItem.accessibilityTraits.contains(.notEnabled))

        // Disabled.
        updateSave(demo, label: "Save", enabled: false, busy: false, busyLabel: "Saving")
        XCTAssertTrue(saveItem.isAccessibilityElement)
        XCTAssertEqual(saveItem.accessibilityLabel, "Save")
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertTrue(saveItem.accessibilityTraits.contains(.notEnabled))
        XCTAssertFalse(saveItem.isEnabled)

        // Busy.
        updateSave(demo, label: "Save", enabled: false, busy: true, busyLabel: "Saving")
        let spinner = try XCTUnwrap(saveItem.customView as? UIActivityIndicatorView)
        XCTAssertTrue(spinner.isAnimating)
        XCTAssertTrue(spinner.isAccessibilityElement)
        XCTAssertEqual(spinner.accessibilityLabel, "Save")
        XCTAssertEqual(spinner.accessibilityValue, "Saving")
        XCTAssertTrue(spinner.accessibilityTraits.contains(.notEnabled))
        XCTAssertEqual(saveItem.accessibilityLabel, "Save")
        XCTAssertEqual(saveItem.accessibilityValue, "Saving")
        XCTAssertTrue(saveItem.accessibilityTraits.contains(.notEnabled))
        XCTAssertFalse(saveItem.isEnabled)
    }

    // MARK: - Helpers

    @MainActor
    private struct MountedToolbar {
        let window: UIWindow
        let navigation: UINavigationController
        let pageHost: UIViewController
        let contentController: UIViewController
        let closeEditor: () -> Void

        var currentContentController: UIViewController? {
            pageHost.children.first { $0 === contentController } ?? pageHost.children.first
        }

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
        var editorContent: UIViewController?

        let view = CobraTabStacks(tabs: [
            CobraTabDescriptor(id: "recipes", title: "Recipes", systemImage: "book"),
        ]) { destination, stack in
            if destination == "recipes" {
                rootStack = stack
                return CobraStackPage(title: "Recipes", controller: UIViewController())
            }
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
        return MountedToolbar(
            window: window,
            navigation: nav,
            pageHost: host,
            contentController: content,
            closeEditor: close
        )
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

    private func findAccessibilityElement(named name: String, in root: UIView) -> NSObject? {
        accessibilityElementsTree(root).first { ($0.accessibilityLabel ?? "").contains(name) }
    }

    private func accessibilityElementsTree(_ root: NSObject) -> [NSObject] {
        if root.isAccessibilityElement { return [root] }
        if let children = root.accessibilityElements as? [NSObject] {
            return children.flatMap(accessibilityElementsTree)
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
