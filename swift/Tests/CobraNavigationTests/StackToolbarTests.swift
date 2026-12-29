@testable import CobraNavigation
import UIKit
import XCTest

@MainActor
final class StackToolbarTests: XCTestCase {
    private final class StubAction: CobraStackToolbarAction {
        let id: String
        let label: String
        let systemImage: String?
        let enabled: Bool
        let busy: Bool
        let busyLabel: String?
        let onClick: () -> Void

        init(
            id: String,
            label: String,
            systemImage: String? = nil,
            enabled: Bool = true,
            busy: Bool = false,
            busyLabel: String? = nil,
            onClick: @escaping () -> Void = {}
        ) {
            self.id = id
            self.label = label
            self.systemImage = systemImage
            self.enabled = enabled
            self.busy = busy
            self.busyLabel = busyLabel
            self.onClick = onClick
        }
    }

    private final class StubToolbar: CobraStackToolbar {
        var title: String {
            didSet { if oldValue != title { notify() } }
        }
        var actions: [StubAction] {
            didSet { notify() }
        }
        private var observers: [(UUID, () -> Void)] = []
        var observerCount: Int { observers.count }

        init(title: String, actions: [StubAction] = []) {
            self.title = title
            self.actions = actions
        }

        func observe(onChange: @escaping () -> Void) -> () -> Void {
            let token = UUID()
            observers.append((token, onChange))
            return { [weak self] in
                self?.observers.removeAll { $0.0 == token }
            }
        }

        private func notify() {
            for (_, listener) in observers { listener() }
        }
    }

    func testActionsKeepOrderSymbolsFallbackIdentityAndLifecycleGuards() throws {
        var shareTaps = 0, saveTaps = 0, replacedSaveTaps = 0
        let toolbar = StubToolbar(
            title: "Recipe",
            actions: [
                StubAction(id: "share", label: "Share", systemImage: "square.and.arrow.up", onClick: { shareTaps += 1 }),
                StubAction(id: "save", label: "Save", systemImage: "not.a.real.symbol.name", onClick: { saveTaps += 1 }),
            ]
        )
        let content = UIViewController()
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: content)
        }
        let host = try XCTUnwrap(stack.controller.topViewController)
        XCTAssertEqual(host.title, "Recipe")
        XCTAssertEqual(toolbar.observerCount, 1)

        // rightBarButtonItems[0] is trailing-most; actions list order is [share, save], so reversed is [save, share].
        let items = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertEqual(items.count, 2)
        let saveItem = items[0]
        let shareItem = items[1]
        XCTAssertNotNil(shareItem.image)
        XCTAssertNil(shareItem.title)
        XCTAssertEqual(shareItem.accessibilityLabel, "Share")
        XCTAssertNil(saveItem.image, "unknown SF Symbol falls back to text label")
        XCTAssertEqual(saveItem.title, "Save")
        XCTAssertEqual(saveItem.accessibilityLabel, "Save")

        let shareAction = try XCTUnwrap(shareItem.primaryAction)
        let saveAction = try XCTUnwrap(saveItem.primaryAction)
        UIControl().sendAction(shareAction)
        UIControl().sendAction(saveAction)
        XCTAssertEqual(shareTaps, 1)
        XCTAssertEqual(saveTaps, 1)

        // Updating keeps the same UIBarButtonItem for matching id and swaps callback.
        toolbar.title = "Updated"
        toolbar.actions = [
            StubAction(id: "share", label: "Share", systemImage: "square.and.arrow.up", enabled: false, onClick: { shareTaps += 1 }),
            StubAction(id: "save", label: "Publish", busy: false, onClick: { replacedSaveTaps += 1 }),
        ]
        XCTAssertEqual(host.title, "Updated")
        let updatedItems = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertTrue(updatedItems[0] === saveItem, "keeping id keeps the button")
        XCTAssertTrue(updatedItems[1] === shareItem, "keeping id keeps the button")
        XCTAssertEqual(saveItem.title, "Publish")
        XCTAssertFalse(shareItem.isEnabled)
        UIControl().sendAction(shareAction)
        UIControl().sendAction(saveAction)
        XCTAssertEqual(shareTaps, 1, "disabled action runs nothing")
        XCTAssertEqual(saveTaps, 1, "old callback must not run")
        XCTAssertEqual(replacedSaveTaps, 1, "new callback runs once")

        // Busy shows spinner with label, busyLabel value, and notEnabled trait, and refuses taps.
        toolbar.actions = [
            StubAction(id: "save", label: "Publish", busy: true, busyLabel: "Publishing", onClick: { replacedSaveTaps += 1 }),
        ]
        let spinner = try XCTUnwrap(saveItem.customView as? UIActivityIndicatorView)
        XCTAssertTrue(spinner.isAnimating)
        XCTAssertTrue(spinner.isAccessibilityElement)
        XCTAssertEqual(spinner.accessibilityLabel, "Publish")
        XCTAssertEqual(spinner.accessibilityValue, "Publishing")
        XCTAssertTrue(spinner.accessibilityTraits.contains(.notEnabled))
        XCTAssertFalse(saveItem.isEnabled)
        UIControl().sendAction(saveAction)
        UIControl().sendAction(shareAction)
        XCTAssertEqual(replacedSaveTaps, 1, "busy action runs nothing")
        XCTAssertEqual(shareTaps, 1, "removed action runs nothing")

        // Retiring the stack unsubscribes and stops kept actions from firing.
        toolbar.actions = [
            StubAction(id: "save", label: "Publish", enabled: true, busy: false, onClick: { replacedSaveTaps += 1 }),
        ]
        XCTAssertNil(saveItem.customView)
        stack.retire()
        XCTAssertEqual(toolbar.observerCount, 0)
        UIControl().sendAction(saveAction)
        XCTAssertEqual(replacedSaveTaps, 1, "closed page action runs nothing")
        toolbar.title = "After retire"
        XCTAssertEqual(host.title, "Updated")
    }

    func testCanonicallyEquivalentUnicodeIDsStayDistinctLikeKotlinStrings() throws {
        var composedTaps = 0, decomposedTaps = 0
        let toolbar = StubToolbar(
            title: "Unicode",
            actions: [
                StubAction(id: "\u{00E9}", label: "First", onClick: { composedTaps += 1 }),
                StubAction(id: "e\u{0301}", label: "Second", onClick: { decomposedTaps += 1 }),
            ]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        let host = try XCTUnwrap(stack.controller.topViewController)
        let items = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertEqual(items.count, 2)
        XCTAssertFalse(items[0] === items[1])
        XCTAssertEqual(items[0].title, "Second")
        XCTAssertEqual(items[1].title, "First")

        UIControl().sendAction(try XCTUnwrap(items[1].primaryAction))
        UIControl().sendAction(try XCTUnwrap(items[0].primaryAction))
        XCTAssertEqual(composedTaps, 1)
        XCTAssertEqual(decomposedTaps, 1)
        stack.retire()
    }

    func testUnpairedSurrogateObjectiveCIDsStayDistinctAcrossRemoval() throws {
        final class ObjCAction: NSObject, CobraStackToolbarAction {
            @objc(id) let rawID: NSString
            var id: String { rawID as String }
            let label: String
            let systemImage: String? = nil
            let enabled: Bool = true
            let busy: Bool = false
            let busyLabel: String? = nil
            let onClick: () -> Void

            init(codeUnit: unichar, label: String, onClick: @escaping () -> Void) {
                var value = codeUnit
                rawID = NSString(characters: &value, length: 1)
                self.label = label
                self.onClick = onClick
            }
        }

        final class ObjCToolbar: CobraStackToolbar {
            var title = "Surrogates"
            var actions: [ObjCAction] { didSet { notify() } }
            private var observers: [(UUID, () -> Void)] = []
            init(actions: [ObjCAction]) { self.actions = actions }
            func observe(onChange: @escaping () -> Void) -> () -> Void {
                let token = UUID()
                observers.append((token, onChange))
                return { [weak self] in self?.observers.removeAll { $0.0 == token } }
            }
            private func notify() { for (_, l) in observers { l() } }
        }

        var firstTaps = 0, secondTaps = 0
        let first = ObjCAction(codeUnit: 0xD800, label: "First", onClick: { firstTaps += 1 })
        let second = ObjCAction(codeUnit: 0xD801, label: "Second", onClick: { secondTaps += 1 })
        // Both bridge to U+FFFD as Swift Strings, yet their Obj-C NSString UTF-16 units differ.
        XCTAssertEqual(first.id, second.id)
        let toolbar = ObjCToolbar(actions: [first, second])
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        let host = try XCTUnwrap(stack.controller.topViewController)
        let items = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertEqual(items.count, 2)
        let secondItem = items[0]
        let firstItem = items[1]
        XCTAssertFalse(firstItem === secondItem)
        let removedFirstAction = try XCTUnwrap(firstItem.primaryAction)

        UIControl().sendAction(removedFirstAction)
        UIControl().sendAction(try XCTUnwrap(secondItem.primaryAction))
        XCTAssertEqual(firstTaps, 1)
        XCTAssertEqual(secondTaps, 1)

        // Removing U+D800 keeps U+D801's original UIBarButtonItem and ensures removed U+D800's action runs nothing.
        toolbar.actions = [second]
        let remaining = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertEqual(remaining.count, 1)
        XCTAssertTrue(remaining[0] === secondItem, "surviving action must keep its original UIBarButtonItem")
        UIControl().sendAction(removedFirstAction)
        XCTAssertEqual(firstTaps, 1, "removed U+D800 action must not fire")
        XCTAssertEqual(secondTaps, 1, "removed U+D800 action must not invoke U+D801")
        UIControl().sendAction(try XCTUnwrap(secondItem.primaryAction))
        XCTAssertEqual(secondTaps, 2)
        stack.retire()
    }
}
