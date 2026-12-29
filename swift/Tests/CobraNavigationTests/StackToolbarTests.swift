@testable import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class StackToolbarTests: XCTestCase {
    private var window: UIWindow!
    private var animationsWereEnabled = true

    override func setUp() async throws {
        // Before iOS 27 an animated tab change never finishes in a test process without a window scene (#111).
        animationsWereEnabled = UIView.areAnimationsEnabled
        if #unavailable(iOS 27) { UIView.setAnimationsEnabled(false) }
        window = UIWindow(frame: UIScreen.main.bounds)
        window.makeKeyAndVisible()
    }

    override func tearDown() async throws {
        window?.isHidden = true
        window?.rootViewController = nil
        window = nil
        UIView.setAnimationsEnabled(animationsWereEnabled)
    }

    private final class StubAction: CobraStackToolbarAction {
        let id: String
        let label: String
        let systemImage: String?
        let enabled: Bool
        let busy: Bool
        let busyLabel: String?
        let onClick: () -> Void
        var onDeinit: (() -> Void)?

        init(
            id: String,
            label: String,
            systemImage: String? = nil,
            enabled: Bool = true,
            busy: Bool = false,
            busyLabel: String? = nil,
            onClick: @escaping () -> Void = {},
            onDeinit: (() -> Void)? = nil
        ) {
            self.id = id
            self.label = label
            self.systemImage = systemImage
            self.enabled = enabled
            self.busy = busy
            self.busyLabel = busyLabel
            self.onClick = onClick
            self.onDeinit = onDeinit
        }

        deinit {
            onDeinit?()
        }
    }

    private final class StubToolbar: CobraStackToolbar {
        private var storedTitle: String
        var title: String {
            get {
                let hook = onReadTitle
                onReadTitle = nil
                hook?()
                return storedTitle
            }
            set {
                if storedTitle != newValue {
                    storedTitle = newValue
                    notify()
                }
            }
        }
        private var storedActions: [StubAction]
        var actions: [StubAction] {
            get {
                let captured = storedActions
                let hook = onReadActions
                onReadActions = nil
                hook?()
                return onReadActionsReturnsCaptured ? captured : storedActions
            }
            set {
                storedActions = newValue
                notify()
            }
        }
        var onObserve: (() -> Void)?
        var onUnsubscribe: (() -> Void)?
        var onReadTitle: (() -> Void)?
        var onReadActions: (() -> Void)?
        var onReadActionsReturnsCaptured = false
        private var observers: [(UUID, () -> Void)] = []
        var observerCount: Int { observers.count }

        init(title: String, actions: [StubAction] = []) {
            self.storedTitle = title
            self.storedActions = actions
        }

        func observe(onChange: @escaping () -> Void) -> () -> Void {
            let token = UUID()
            observers.append((token, onChange))
            let hook = onObserve
            onObserve = nil
            hook?()
            return { [weak self] in
                self?.observers.removeAll { $0.0 == token }
                let unsub = self?.onUnsubscribe
                self?.onUnsubscribe = nil
                unsub?()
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
        mount(stack.controller)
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

        // Busy exposes the busy container as the sole accessibility element and refuses taps.
        toolbar.actions = [
            StubAction(id: "save", label: "Publish", busy: true, busyLabel: "Publishing", onClick: { replacedSaveTaps += 1 }),
        ]
        let busyView = try XCTUnwrap(saveItem.customView)
        let spinner = try XCTUnwrap(busyView.subviews.compactMap { $0 as? UIActivityIndicatorView }.first)
        XCTAssertTrue(spinner.isAnimating)
        XCTAssertFalse(spinner.isAccessibilityElement, "inner spinner must not duplicate busy container accessibility")
        XCTAssertFalse(saveItem.isAccessibilityElement, "busy view is the sole busy accessibility element")
        XCTAssertNil(saveItem.accessibilityLabel)
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertTrue(busyView.isAccessibilityElement)
        XCTAssertEqual(busyView.accessibilityLabel, "Publish")
        XCTAssertEqual(busyView.accessibilityValue, "Publishing")
        XCTAssertTrue(busyView.accessibilityTraits.contains(.notEnabled))
        XCTAssertFalse(saveItem.isEnabled)
        UIControl().sendAction(saveAction)
        UIControl().sendAction(shareAction)
        XCTAssertEqual(replacedSaveTaps, 1, "busy action runs nothing")
        XCTAssertEqual(shareTaps, 1, "removed action runs nothing")

        // Clearing busy restores item accessibility and clears busy view accessibility.
        toolbar.actions = [
            StubAction(id: "save", label: "Publish", enabled: true, busy: false, onClick: { replacedSaveTaps += 1 }),
        ]
        XCTAssertNil(saveItem.customView)
        XCTAssertTrue(saveItem.isAccessibilityElement)
        XCTAssertEqual(saveItem.accessibilityLabel, "Publish")
        XCTAssertNil(saveItem.accessibilityValue)
        XCTAssertFalse(busyView.isAccessibilityElement)

        // Retiring the stack unsubscribes and stops kept actions from firing.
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
        mount(stack.controller)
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

    func testUpdateDuringAttachmentIsReflectedInBar() throws {
        // Case 1: mutation triggered inside observe() during attachment.
        let observeMutating = StubToolbar(title: "Initial", actions: [StubAction(id: "save", label: "Save")])
        observeMutating.onObserve = {
            observeMutating.title = "Mutated in observe"
            observeMutating.actions = [StubAction(id: "publish", label: "Publish")]
        }
        let stackA = TabPageStack(tab: "a") { _, _ in
            CobraStackPage(toolbar: observeMutating, controller: UIViewController())
        }
        let hostA = try XCTUnwrap(stackA.controller.topViewController)
        XCTAssertEqual(hostA.title, "Mutated in observe")
        XCTAssertEqual(hostA.navigationItem.rightBarButtonItems?.map(\.title), ["Publish"])
        stackA.retire()

        // Case 2: during the first render, actions getter publishes new actions and returns its captured old list.
        // Without an observer registered before the first render, the update would be lost and the bar would stay on "Save".
        var titleReads = 0
        let readMutating = StubToolbar(title: "Stale", actions: [StubAction(id: "save", label: "Save")])
        readMutating.onReadTitle = { titleReads += 1 }
        readMutating.onReadActionsReturnsCaptured = true
        readMutating.onReadActions = {
            XCTAssertEqual(readMutating.observerCount, 1, "observer must already be registered before the first actions read")
            readMutating.title = "Fresh during read"
            readMutating.actions = [StubAction(id: "done", label: "Done")]
        }
        let stackB = TabPageStack(tab: "b") { _, _ in
            let page = CobraStackPage(toolbar: readMutating, controller: UIViewController())
            XCTAssertEqual(titleReads, 0, "CobraStackPage.init must not read title before observer attachment")
            return page
        }
        let hostB = try XCTUnwrap(stackB.controller.topViewController)
        XCTAssertEqual(titleReads, 1)
        XCTAssertEqual(hostB.title, "Fresh during read")
        XCTAssertEqual(hostB.navigationItem.rightBarButtonItems?.map(\.title), ["Done"])
        stackB.retire()

        // Case 3: retiring the stack from observe() during attachment of a pushed page unsubscribes cleanly.
        var pushRetireStack: TabPageStack?
        var rootMove: CobraTabStacks.Stack?
        let pushedToolbar = StubToolbar(title: "Pushed", actions: [StubAction(id: "save", label: "Save")])
        pushedToolbar.onObserve = { pushRetireStack?.retire() }
        let stackC = TabPageStack(tab: "c") { destination, moves in
            if destination == "c" {
                rootMove = moves
                return CobraStackPage(title: "Root", controller: UIViewController())
            }
            return CobraStackPage(toolbar: pushedToolbar, controller: UIViewController())
        }
        pushRetireStack = stackC
        mount(stackC.controller)
        rootMove?.open("child")
        XCTAssertEqual(pushedToolbar.observerCount, 0, "observer must be cleaned up if stack retires during attachment")
        stackC.retire()
    }

    func testSwiftConformerDuplicateActionIDsAreRejectedAndKeepLastValidItems() throws {
        var validTaps = 0
        var invalidTaps = 0
        let toolbar = StubToolbar(
            title: "Duplicates",
            actions: [
                StubAction(id: "save", label: "First", onClick: { invalidTaps += 1 }),
                StubAction(id: "save", label: "Second", onClick: { invalidTaps += 1 }),
            ]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        XCTAssertNil(host.navigationItem.rightBarButtonItems, "initial duplicate IDs must not mount any bar items")

        // Apply valid actions.
        toolbar.actions = [
            StubAction(id: "share", label: "Share", systemImage: "square.and.arrow.up", onClick: {}),
            StubAction(id: "save", label: "Save", onClick: { validTaps += 1 }),
        ]
        let validItems = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertEqual(validItems.count, 2)
        let saveItem = validItems[0]
        let shareItem = validItems[1]
        UIControl().sendAction(try XCTUnwrap(saveItem.primaryAction))
        XCTAssertEqual(validTaps, 1)

        // Mutate to duplicate IDs: bar keeps last valid items and invokes last valid callback.
        toolbar.actions = [
            StubAction(id: "save", label: "Bad 1", onClick: { invalidTaps += 1 }),
            StubAction(id: "save", label: "Bad 2", onClick: { invalidTaps += 1 }),
        ]
        let afterDuplicate = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
        XCTAssertEqual(afterDuplicate.count, 2)
        XCTAssertTrue(afterDuplicate[0] === saveItem)
        XCTAssertTrue(afterDuplicate[1] === shareItem)
        XCTAssertEqual(saveItem.title, "Save")
        UIControl().sendAction(try XCTUnwrap(saveItem.primaryAction))
        XCTAssertEqual(validTaps, 2, "kept valid button still invokes last valid callback after duplicate-ID rejection")
        XCTAssertEqual(invalidTaps, 0, "rejected duplicate callbacks must never run")

        // Mutate to blank labels (matching Kotlin Char.isWhitespace() including U+001C..U+001F and space separators): rejected.
        for blank in ["", "   \t\n ", "\u{001C}\u{001D}\u{001E}\u{001F}", "\u{00A0}", "\u{2007}", "\u{202F}"] {
            toolbar.actions = [
                StubAction(id: "save", label: blank, onClick: { invalidTaps += 1 }),
            ]
            let afterBlank = try XCTUnwrap(host.navigationItem.rightBarButtonItems)
            XCTAssertEqual(afterBlank.count, 2)
            XCTAssertTrue(afterBlank[0] === saveItem)
            XCTAssertTrue(afterBlank[1] === shareItem)
            XCTAssertEqual(saveItem.title, "Save")
        }
        UIControl().sendAction(try XCTUnwrap(saveItem.primaryAction))
        XCTAssertEqual(validTaps, 3, "kept valid button still invokes last valid callback after blank-label rejection")
        XCTAssertEqual(invalidTaps, 0, "rejected blank-label callbacks must never run")
        stack.retire()
    }

    func testRetiringInsideConformerGetterDoesNotRepopulateBar() throws {
        var retiringTaps = 0
        let toolbar = StubToolbar(
            title: "Original",
            actions: [StubAction(id: "save", label: "Save", onClick: { retiringTaps += 1 })]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        let originalItem = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first)

        // When the next update reads actions, synchronously retire the stack.
        toolbar.onReadActions = { stack.retire() }
        toolbar.title = "Should not apply"
        XCTAssertEqual(host.title, "Original", "title must not be written after getter retires the stack")
        XCTAssertTrue(host.navigationItem.rightBarButtonItems?.first === originalItem)
        XCTAssertEqual(toolbar.observerCount, 0)
        UIControl().sendAction(try XCTUnwrap(originalItem.primaryAction))
        XCTAssertEqual(retiringTaps, 0, "retired action must not run")
    }

    func testRetiringInsideConformerGetterDuringTapDoesNotInvokeAction() throws {
        var retiringTaps = 0
        let toolbar = StubToolbar(
            title: "Active",
            actions: [StubAction(id: "save", label: "Save", onClick: { retiringTaps += 1 })]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        let action = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

        toolbar.onReadActions = { stack.retire() }
        UIControl().sendAction(action)
        XCTAssertEqual(retiringTaps, 0, "action must not run if getter retires the stack mid-tap")
    }

    func testSameIDUpdateInsideConformerGetterDuringTapDoesNotInvokeEitherCallback() throws {
        for replacementEnabled in [false, true] {
            var staleTaps = 0
            var replacementTaps = 0
            let toolbar = StubToolbar(
                title: "Active",
                actions: [StubAction(id: "save", label: "Save", enabled: true, busy: false, onClick: { staleTaps += 1 })]
            )
            let stack = TabPageStack(tab: "home") { _, _ in
                CobraStackPage(toolbar: toolbar, controller: UIViewController())
            }
            mount(stack.controller)
            let host = try XCTUnwrap(stack.controller.topViewController)
            let action = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

            // Getter captures the old array, synchronously publishes a replacement with the same ID
            // (either disabled/busy or still enabled/idle), then returns the captured array:
            // the in-flight tap must invoke neither the stale nor the replacement callback.
            toolbar.onReadActionsReturnsCaptured = true
            toolbar.onReadActions = {
                toolbar.actions = [
                    StubAction(
                        id: "save",
                        label: "Save",
                        enabled: replacementEnabled,
                        busy: !replacementEnabled,
                        busyLabel: replacementEnabled ? nil : "Saving",
                        onClick: { replacementTaps += 1 }
                    ),
                ]
            }
            UIControl().sendAction(action)
            XCTAssertEqual(staleTaps, 0, "stale callback must not run (replacementEnabled=\(replacementEnabled))")
            XCTAssertEqual(replacementTaps, 0, "replacement callback must not run on the original tap (replacementEnabled=\(replacementEnabled))")
            stack.retire()
        }
    }

    func testTapFiredDuringInProgressToolbarUpdateRunsNothing() throws {
        var taps = 0
        let toolbar = StubToolbar(
            title: "Initial",
            actions: [StubAction(id: "save", label: "Save", onClick: { taps += 1 })]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        let action = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

        toolbar.onReadTitle = { UIControl().sendAction(action) }
        toolbar.title = "Updating"
        XCTAssertEqual(taps, 0, "tap fired while apply() is in progress must run nothing")
        stack.retire()
    }

    func testTapFiredBeforeBarAppliesEnabledTransitionRunsNothing() throws {
        var taps = 0
        var retainedAction: UIAction?
        let toolbar = StubToolbar(
            title: "Initial",
            actions: [StubAction(id: "save", label: "Save", enabled: false, busy: false, onClick: { taps += 1 })]
        )
        // Observer registered before mounting runs before the bar's observer applies the enabled transition.
        let stop = toolbar.observe {
            if let retainedAction {
                UIControl().sendAction(retainedAction)
            }
        }
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        retainedAction = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

        toolbar.actions = [StubAction(id: "save", label: "Save", enabled: true, busy: false, onClick: { taps += 1 })]
        XCTAssertEqual(taps, 0, "tap fired while mounted bar is still disabled must run nothing")
        stop()
        stack.retire()
    }

    func testConformerRebuildingActionObjectsOnEachReadDispatchesTapsAndRespectsGuards() throws {
        final class RebuildingToolbar: CobraStackToolbar {
            var title = "Rebuilt"
            var enabled = true { didSet { notify() } }
            var busy = false { didSet { notify() } }
            var taps = 0
            private var observers: [(UUID, () -> Void)] = []

            var actions: [StubAction] {
                // Returns a fresh class instance on every read with the same stable ID and state.
                [StubAction(id: "save", label: "Save", enabled: enabled, busy: busy, busyLabel: "Saving", onClick: { [weak self] in
                    self?.taps += 1
                })]
            }

            func observe(onChange: @escaping () -> Void) -> () -> Void {
                let token = UUID()
                observers.append((token, onChange))
                return { [weak self] in self?.observers.removeAll { $0.0 == token } }
            }

            private func notify() {
                for (_, listener) in observers { listener() }
            }
        }

        let toolbar = RebuildingToolbar()
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        let action = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

        UIControl().sendAction(action)
        UIControl().sendAction(action)
        XCTAssertEqual(toolbar.taps, 2, "fresh action objects with matching stable ID and state must still dispatch taps")

        toolbar.enabled = false
        UIControl().sendAction(action)
        XCTAssertEqual(toolbar.taps, 2, "disabled rebuilt action must run nothing")

        toolbar.enabled = true
        toolbar.busy = true
        UIControl().sendAction(action)
        XCTAssertEqual(toolbar.taps, 2, "busy rebuilt action must run nothing")

        toolbar.busy = false
        UIControl().sendAction(action)
        XCTAssertEqual(toolbar.taps, 3)

        stack.retire()
        UIControl().sendAction(action)
        XCTAssertEqual(toolbar.taps, 3, "retired rebuilt action must run nothing")
    }

    func testEarlierObserverDuringCallbackOnlySwapInvokesLatestCallbackNotSupersededOne() throws {
        var oldTaps = 0
        var newTaps = 0
        var retainedAction: UIAction?
        let toolbar = StubToolbar(
            title: "Initial",
            actions: [StubAction(id: "save", label: "Save", enabled: true, busy: false, onClick: { oldTaps += 1 })]
        )
        let stop = toolbar.observe {
            if let retainedAction {
                UIControl().sendAction(retainedAction)
            }
        }
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        retainedAction = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

        toolbar.actions = [StubAction(id: "save", label: "Save", enabled: true, busy: false, onClick: { newTaps += 1 })]
        XCTAssertEqual(oldTaps, 0, "superseded callback must never run")
        XCTAssertEqual(newTaps, 1, "latest callback set for the id runs once")
        stop()
        stack.retire()
    }

    func testOffMainSameIDUpdateDuringTapDoesNotInvokeStaleCallback() throws {
        var staleTaps = 0
        var replacementTaps = 0
        let toolbar = StubToolbar(
            title: "Active",
            actions: [StubAction(id: "save", label: "Save", enabled: true, busy: false, onClick: { staleTaps += 1 })]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)
        let action = try XCTUnwrap(host.navigationItem.rightBarButtonItems?.first?.primaryAction)

        toolbar.onReadActionsReturnsCaptured = true
        toolbar.onReadActions = {
            let group = DispatchGroup()
            group.enter()
            DispatchQueue.global().async {
                toolbar.actions = [
                    StubAction(id: "save", label: "Save", enabled: false, busy: true, busyLabel: "Saving", onClick: { replacementTaps += 1 }),
                ]
                group.leave()
            }
            group.wait()
        }
        UIControl().sendAction(action)
        XCTAssertEqual(staleTaps, 0, "off-main notification during tap must block stale callback")
        XCTAssertEqual(replacementTaps, 0)
        stack.retire()
    }

    func testRetiringFromReplacedActionDeinitLeavesToolbarClosed() throws {
        var newTaps = 0
        var stackRef: TabPageStack?
        let toolbar = StubToolbar(
            title: "Active",
            actions: [
                StubAction(
                    id: "save",
                    label: "Save",
                    onDeinit: {
                        MainActor.assumeIsolated { stackRef?.retire() }
                    }
                ),
            ]
        )
        let stack = TabPageStack(tab: "home") { _, _ in
            CobraStackPage(toolbar: toolbar, controller: UIViewController())
        }
        stackRef = stack
        mount(stack.controller)
        let host = try XCTUnwrap(stack.controller.topViewController)

        toolbar.actions = [StubAction(id: "publish", label: "Publish", onClick: { newTaps += 1 })]
        XCTAssertEqual(toolbar.observerCount, 0, "retire triggered by previous action deinit must unsubscribe")
        if let item = host.navigationItem.rightBarButtonItems?.first, let action = item.primaryAction {
            UIControl().sendAction(action)
        }
        XCTAssertEqual(newTaps, 0, "replacement action must not run after deinit retired the stack")
    }

    func testUnsubscribeDuringStackRetirementCannotFireVisiblePageAction() async throws {
        var visibleTaps = 0
        var rootMove: CobraTabStacks.Stack?
        var visibleAction: UIAction?
        let rootToolbar = StubToolbar(title: "Root", actions: [StubAction(id: "add", label: "Add")])
        let childToolbar = StubToolbar(
            title: "Child",
            actions: [StubAction(id: "save", label: "Save", onClick: { visibleTaps += 1 })]
        )
        var childVC: UIViewController?
        let stack = TabPageStack(tab: "home") { destination, moves in
            if destination == "home" {
                rootMove = moves
                return CobraStackPage(toolbar: rootToolbar, controller: UIViewController())
            }
            let vc = UIViewController()
            childVC = vc
            return CobraStackPage(toolbar: childToolbar, controller: vc)
        }
        mount(stack.controller)
        rootMove?.open("child")
        try await until("child visible") { self.isShown(childVC) }
        visibleAction = try XCTUnwrap(childVC?.parent?.navigationItem.rightBarButtonItems?.first?.primaryAction)

        // Root retires first (before child closes); confirm child's toolbar is still open when firing visibleAction.
        var firedWhileChildOpen = false
        rootToolbar.onUnsubscribe = {
            XCTAssertEqual(childToolbar.observerCount, 1, "child toolbar must still be open when root unsubscribes")
            firedWhileChildOpen = true
            if let visibleAction { UIControl().sendAction(visibleAction) }
        }
        stack.retire()
        XCTAssertTrue(firedWhileChildOpen, "root unsubscribe must run while child toolbar is still open")
        XCTAssertEqual(childToolbar.observerCount, 0)
        XCTAssertEqual(visibleTaps, 0, "visible page action must run nothing as soon as stack retirement begins")
    }

    func testRetainedActionRunsNothingWhenCoveredByPushOrHiddenByTabSwitch() async throws {
        var homeTaps = 0
        var pages: [String: UIViewController] = [:]
        var stacks: [String: CobraTabStacks.Stack] = [:]
        let homeToolbar = StubToolbar(
            title: "Home",
            actions: [StubAction(id: "save", label: "Save", onClick: { homeTaps += 1 })]
        )

        let view = CobraTabStacks(tabs: [
            CobraTabDescriptor(id: "home", title: "Home", systemImage: "house"),
            CobraTabDescriptor(id: "settings", title: "Settings", systemImage: "gearshape"),
        ]) { destination, stack in
            let vc = UIViewController()
            pages[destination] = vc
            stacks[destination] = stack
            if destination == "home" {
                return CobraStackPage(toolbar: homeToolbar, controller: vc)
            }
            return CobraStackPage(title: destination.capitalized, controller: vc)
        }

        window.rootViewController = UIHostingController(rootView: view)
        window.layoutIfNeeded()
        try await until("home shown") { self.isShown(pages["home"]) }

        let homeHost = try XCTUnwrap(pages["home"]?.parent)
        let homeAction = try XCTUnwrap(homeHost.navigationItem.rightBarButtonItems?.first?.primaryAction)
        UIControl().sendAction(homeAction)
        XCTAssertEqual(homeTaps, 1, "visible page action runs once")

        // Push a covering page onto the same stack: retained action from covered page must run nothing.
        try XCTUnwrap(stacks["home"]).open("detail")
        try await until("detail shown") { self.isShown(pages["detail"]) }
        UIControl().sendAction(homeAction)
        XCTAssertEqual(homeTaps, 1, "covered page action runs nothing after push")

        // Close covering page: home is visible again and runs once.
        try XCTUnwrap(stacks["detail"]).close()
        try await until("home visible again") { self.isShown(pages["home"]) }
        UIControl().sendAction(homeAction)
        XCTAssertEqual(homeTaps, 2)

        // Switch to Settings tab: retained action from hidden tab must run nothing.
        let tabs = try XCTUnwrap(tabController(in: window.rootViewController))
        tabs.selectedIndex = 1
        tabs.delegate?.tabBarController?(tabs, didSelect: try XCTUnwrap(tabs.selectedViewController))
        try await until("settings shown") { self.isShown(pages["settings"]) }
        UIControl().sendAction(homeAction)
        XCTAssertEqual(homeTaps, 2, "hidden tab action runs nothing after switching tabs")

        // Switch back to Home tab: visible again and runs once.
        tabs.selectedIndex = 0
        tabs.delegate?.tabBarController?(tabs, didSelect: try XCTUnwrap(tabs.selectedViewController))
        try await until("home back") { self.isShown(pages["home"]) }
        UIControl().sendAction(homeAction)
        XCTAssertEqual(homeTaps, 3)
    }

    // MARK: - Helpers

    private func mount(_ controller: UINavigationController) {
        window.rootViewController = controller
        window.layoutIfNeeded()
        controller.topViewController?.loadViewIfNeeded()
        window.layoutIfNeeded()
    }

    private func isShown(_ page: UIViewController?) -> Bool {
        guard let page, let navigation = page.navigationController else { return false }
        return page.viewIfLoaded?.window === window && page.parent === navigation.topViewController
            && navigation.transitionCoordinator == nil && navigation.view.window === window
    }

    private func tabController(in controller: UIViewController?) -> UITabBarController? {
        guard let controller else { return nil }
        return controller as? UITabBarController ?? controller.children.lazy.compactMap { self.tabController(in: $0) }.first
    }

    private func until(_ what: String, _ condition: () -> Bool) async throws {
        for _ in 0..<500 where !condition() { try await Task.sleep(nanoseconds: 10_000_000) }
        XCTAssertTrue(condition(), "Timed out: \(what)")
    }
}
