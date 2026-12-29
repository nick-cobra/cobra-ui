import SwiftUI
import UIKit

/// One trailing button in a native iOS navigation bar described by `CobraStackToolbar`.
///
/// An app using Kotlin's `CobraToolbarAction` adds a one-line conformance:
/// `extension CobraToolbarAction: @retroactive CobraStackToolbarAction {}`
public protocol CobraStackToolbarAction {
    var id: String { get }
    var label: String { get }
    var systemImage: String? { get }
    var enabled: Bool { get }
    var busy: Bool { get }
    var busyLabel: String? { get }
    var onClick: () -> Void { get }
}

/// Mutable navigation bar title and trailing actions for a `CobraStackPage`.
///
/// An app using Kotlin's `CobraToolbar` adds a one-line conformance:
/// `extension CobraToolbar: @retroactive CobraStackToolbar {}`
public protocol CobraStackToolbar: AnyObject {
    associatedtype Action: CobraStackToolbarAction
    var title: String { get }
    var actions: [Action] { get }
    func observe(onChange: @escaping () -> Void) -> () -> Void
}

/// One page of `CobraTabStacks`.
@MainActor
public struct CobraStackPage {
    let title: String
    let toolbar: ToolbarBinding?
    let controller: UIViewController
    let mayClose: () -> Bool
    let askToClose: () -> Void

    /// - Parameters:
    ///   - title: the title in the navigation bar.
    ///   - controller: a new controller for each page.
    ///   - mayClose: called before Back closes the page. `false` keeps it.
    ///   - askToClose: called once after `mayClose` returned `false`, to show the app's question. After a swipe, this
    ///     is when the finger has lifted.
    public init(
        title: String, controller: UIViewController,
        mayClose: @escaping () -> Bool = { true }, askToClose: @escaping () -> Void = {}
    ) {
        self.title = title
        self.toolbar = nil
        self.controller = controller
        self.mayClose = mayClose
        self.askToClose = askToClose
    }

    /// - Parameters:
    ///   - toolbar: mutable title and trailing bar buttons for this page.
    ///   - controller: a new controller for each page.
    ///   - mayClose: called before Back closes the page. `false` keeps it.
    ///   - askToClose: called once after `mayClose` returned `false`, to show the app's question. After a swipe, this
    ///     is when the finger has lifted.
    public init<Toolbar: CobraStackToolbar>(
        toolbar: Toolbar, controller: UIViewController,
        mayClose: @escaping () -> Bool = { true }, askToClose: @escaping () -> Void = {}
    ) {
        self.title = ""
        self.toolbar = ToolbarBinding(toolbar)
        self.controller = controller
        self.mayClose = mayClose
        self.askToClose = askToClose
    }
}

/// Native tabs with a native page stack in each. `CobraTabHost` and `CobraNavigationHost` give an app full control.
@MainActor
public struct CobraTabStacks: View {
    /// Moves for one page. They do nothing while that page is not the visible one of its tab, or while a page moves.
    public struct Stack {
        /// Opens a page above this one.
        public let open: (_ destination: String) -> Void
        /// Closes this page without asking. The first page of a tab stays.
        public let close: () -> Void
    }

    private let tabs: [CobraTabDescriptor<String>]
    private let page: @MainActor (String, Stack) -> CobraStackPage
    @State private var selection: String
    @StateObject private var stacks: TabPageStacks

    /// - Parameters:
    ///   - tabs: the tabs. The id of a tab is the destination of its first page.
    ///   - page: makes the page of a destination. When the view is drawn again, pages that open later use the new one.
    public init(
        tabs: [CobraTabDescriptor<String>],
        page: @escaping @MainActor (_ destination: String, _ stack: Stack) -> CobraStackPage
    ) {
        self.tabs = tabs
        self.page = page
        _selection = State(initialValue: tabs.first?.id ?? "")
        _stacks = StateObject(wrappedValue: TabPageStacks(makePage: page))
    }

    public var body: some View {
        let _ = stacks.pages.make = page
        CobraTabHost(selection: $selection, tabs: tabs) { tab in
            CobraTabContent(
                CobraControllerHost(
                    factory: { [stacks] in stacks.controller(for: tab) },
                    onDismantle: { [stacks] _ in stacks.retire(tab) }
                ),
                barVisible: true
            )
            // The pages make their own room for the keyboard.
            .ignoresSafeArea(.keyboard)
        }
    }
}

@MainActor
private final class TabPageStacks: ObservableObject {
    /// The app's function of the latest drawing. The stacks share it.
    final class Pages {
        var make: @MainActor (String, CobraTabStacks.Stack) -> CobraStackPage
        init(make: @escaping @MainActor (String, CobraTabStacks.Stack) -> CobraStackPage) { self.make = make }
    }

    let pages: Pages
    private var stacks: [String: TabPageStack] = [:]

    init(makePage: @escaping @MainActor (String, CobraTabStacks.Stack) -> CobraStackPage) {
        pages = Pages(make: makePage)
    }

    func controller(for tab: String) -> UIViewController {
        stacks[tab]?.retire()
        let stack = TabPageStack(tab: tab) { [pages] in pages.make($0, $1) }
        stacks[tab] = stack
        return stack.controller
    }

    func retire(_ tab: String) { stacks.removeValue(forKey: tab)?.retire() }
}

/// The pages of one tab. It makes every identity that the host needs.
@MainActor
final class TabPageStack {
    private(set) lazy var controller = makeCobraNavigationController(root: makeController(for: root))
    private let makePage: @MainActor (String, CobraTabStacks.Stack) -> CobraStackPage
    private let root: CobraNavigationEntry
    private let identity: CobraNavigationHostIdentity
    private let permit = CobraSystemPopPermit()
    private var hasFirstPage = false
    private var isRetired = false
    private let livePages = NSHashTable<StackPageController>.weakObjects()
    private var refusedSwipe: (page: CobraNavigationEntryAddress, token: String, ask: () -> Void)?
    private lazy var gates = CobraSystemBackGateRegistry(
        onReleaseDeferredResponse: { [weak self] in self?.swipeEnded($0, token: $1, wouldGoBack: true) },
        onCancelDeferredResponse: { [weak self] in self?.swipeEnded($0, token: $1, wouldGoBack: false) }
    )
    private lazy var host = CobraNavigationHost(
        identity: identity, navigationController: controller, rootEntry: root,
        makeController: { [weak self] in self?.makeController(for: $0) },
        onOutcome: { [permit] in
            if case .committed(let request, _) = $0 { _ = permit.consume(for: AnyHashable(request.source)) }
        }
    )

    init(tab: String, makePage: @escaping @MainActor (String, CobraTabStacks.Stack) -> CobraStackPage) {
        self.makePage = makePage
        root = CobraNavigationEntry(id: UUID().uuidString, destination: tab, parentID: nil)
        identity = CobraNavigationHostIdentity(context: "tab-stacks", mount: UUID().uuidString, tab: tab)
        _ = host
        hasFirstPage = true
    }

    func retire() {
        isRetired = true
        refusedSwipe = nil
        for page in controller.viewControllers.compactMap({ $0 as? StackPageController }) { page.retire() }
        for page in livePages.allObjects { page.retire() }
        livePages.removeAllObjects()
        gates.retire()
        host.retire()
    }

    private func makeController(for entry: CobraNavigationEntry) -> UIViewController {
        let address = CobraNavigationEntryAddress(host: identity, entryID: entry.id)
        let page = makePage(entry.destination, CobraTabStacks.Stack(
            open: { [weak self] destination in
                self?.execute(.push(CobraNavigationEntry(
                    id: UUID().uuidString, destination: destination, parentID: entry.id
                )), from: address)
            },
            close: { [weak self] in self?.close(entry, at: address) }
        ))
        let bridge = entry.parentID == nil ? nil : makeBridge(for: page, entry: entry, at: address)
        let pageController = StackPageController(
            page: page,
            bridge: bridge,
            isStackActive: { [weak self] in self?.isRetired == false }
        )
        guard !isRetired else {
            pageController.retire()
            return pageController
        }
        livePages.add(pageController)
        pageController.attachToolbar()
        if isRetired {
            pageController.retire()
            livePages.remove(pageController)
        }
        return pageController
    }

    private func makeBridge(
        for page: CobraStackPage, entry: CobraNavigationEntry, at address: CobraNavigationEntryAddress
    ) -> CobraSystemBackBridgeController {
        let bridge = CobraSystemBackBridgeController(registry: gates)
        bridge.configure(
            registry: gates, route: AnyHashable(address),
            requestOuterPop: { [weak self] in self?.mayClose(page, at: address, swipe: $0) ?? false },
            systemPopPermit: permit,
            onAuthorisedBackButtonPop: { [weak self] in self?.close(entry, at: address) }
        )
        return bridge
    }

    private func close(_ entry: CobraNavigationEntry, at address: CobraNavigationEntryAddress) {
        guard let parentID = entry.parentID else { return }
        execute(.pop(parentID: parentID), from: address)
    }

    var visiblePage: CobraNavigationEntryAddress? { host.visibleEntry }

    /// The host rejects a move from a page that is not visible, and any move while another one runs.
    private func execute(_ operation: CobraNavigationOperation, from page: CobraNavigationEntryAddress) {
        // The app can call this while it makes the first page. The host needs that page.
        guard hasFirstPage else { return }
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: page, operationID: UUID().uuidString), operation: operation
        ))
    }

    func mayClose(_ page: CobraStackPage, at address: CobraNavigationEntryAddress, swipe: String?) -> Bool {
        guard host.visibleEntry == address else { return false }
        if page.mayClose() { return true }
        if let swipe {
            refusedSwipe = (address, swipe, page.askToClose)
        } else {
            page.askToClose()
        }
        return false
    }

    func swipeEnded(_ page: AnyHashable, token: String, wouldGoBack: Bool) {
        guard let refused = refusedSwipe, AnyHashable(refused.page) == page, refused.token == token else { return }
        refusedSwipe = nil
        if wouldGoBack, host.visibleEntry == refused.page { refused.ask() }
    }
}

/// Holds the app's controller, optional toolbar binding, and the Back bridge of its page.
private final class StackPageController: UIViewController {
    private let content: UIViewController
    private let bridge: CobraSystemBackBridgeController?
    private let toolbar: StackPageToolbar?

    init(page: CobraStackPage, bridge: CobraSystemBackBridgeController?, isStackActive: @escaping () -> Bool) {
        content = page.controller
        self.bridge = bridge
        toolbar = page.toolbar.map { StackPageToolbar(binding: $0, isStackActive: isStackActive) }
        super.init(nibName: nil, bundle: nil)
        if toolbar == nil {
            title = page.title
        }
    }

    func attachToolbar() {
        toolbar?.attach(to: self)
    }

    required init?(coder: NSCoder) { return nil }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        for child in [content, bridge].compactMap({ $0 }) {
            addChild(child)
            child.view.frame = view.bounds
            child.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            view.addSubview(child.view)
            child.didMove(toParent: self)
        }
    }

    override func didMove(toParent parent: UIViewController?) {
        super.didMove(toParent: parent)
        if parent == nil { retire() }
    }

    func retire() {
        bridge?.invalidate()
        toolbar?.close()
    }

    override var childForStatusBarStyle: UIViewController? { content }
    override var childForStatusBarHidden: UIViewController? { content }
    override var childForHomeIndicatorAutoHidden: UIViewController? { content }
}

struct ToolbarActionSnapshot {
    let source: AnyObject?
    let key: [UInt16]
    let label: String
    let systemImage: String?
    let enabled: Bool
    let busy: Bool
    let busyLabel: String?
    let onClick: () -> Void

    func matchesApplied(_ other: ToolbarActionSnapshot) -> Bool {
        if let lhs = source, let rhs = other.source, lhs !== rhs {
            return false
        }
        return key == other.key
            && label == other.label
            && systemImage == other.systemImage
            && enabled == other.enabled
            && busy == other.busy
            && busyLabel == other.busyLabel
    }
}

final class ToolbarBinding {
    let readTitle: () -> String
    let readActions: () -> [ToolbarActionSnapshot]
    let observe: (@escaping () -> Void) -> () -> Void

    init<Toolbar: CobraStackToolbar>(_ toolbar: Toolbar) {
        readTitle = { toolbar.title }
        readActions = {
            toolbar.actions.map {
                ToolbarActionSnapshot(
                    source: type(of: $0) is AnyClass ? ($0 as AnyObject) : nil,
                    key: Array($0.id.utf16),
                    label: $0.label,
                    systemImage: $0.systemImage,
                    enabled: $0.enabled,
                    busy: $0.busy,
                    busyLabel: $0.busyLabel,
                    onClick: $0.onClick
                )
            }
        }
        observe = { onChange in toolbar.observe(onChange: onChange) }
    }
}

@MainActor
private final class StackPageToolbar {
    private final class NotificationCounter: @unchecked Sendable {
        private let lock = NSLock()
        private var count: UInt64 = 0

        func increment() {
            lock.lock()
            count &+= 1
            lock.unlock()
        }

        func read() -> UInt64 {
            lock.lock()
            let current = count
            lock.unlock()
            return current
        }
    }

    @MainActor
    private final class ActionSlot {
        let key: [UInt16]
        var item: UIBarButtonItem!
        lazy var spinner: UIActivityIndicatorView = {
            let indicator = UIActivityIndicatorView(style: .medium)
            indicator.isAccessibilityElement = false
            indicator.accessibilityElementsHidden = true
            indicator.isUserInteractionEnabled = false
            indicator.sizeToFit()
            return indicator
        }()
        lazy var busyContainer: UIButton = {
            let container = UIButton(type: .custom)
            container.frame = spinner.bounds
            container.isEnabled = false
            container.isUserInteractionEnabled = false
            spinner.translatesAutoresizingMaskIntoConstraints = false
            container.addSubview(spinner)
            NSLayoutConstraint.activate([
                spinner.centerXAnchor.constraint(equalTo: container.centerXAnchor),
                spinner.centerYAnchor.constraint(equalTo: container.centerYAnchor),
                container.widthAnchor.constraint(greaterThanOrEqualTo: spinner.widthAnchor),
                container.heightAnchor.constraint(greaterThanOrEqualTo: spinner.heightAnchor),
            ])
            return container
        }()

        init(key: [UInt16], onTap: @escaping (ActionSlot) -> Void) {
            self.key = key
            item = UIBarButtonItem(primaryAction: UIAction { [weak self] _ in
                guard let self else { return }
                onTap(self)
            })
        }
    }

    private weak var host: UIViewController?
    private var binding: ToolbarBinding?
    private let isStackActive: () -> Bool
    private var stopObserving: (() -> Void)?
    private var isClosed = false
    private var isApplying = false
    private var needsApplyAgain = false
    private let notificationCounter = NotificationCounter()
    private var appliedNotificationCount: UInt64 = 0
    private var slots: [[UInt16]: ActionSlot] = [:]
    private var appliedActions: [[UInt16]: ToolbarActionSnapshot] = [:]

    init(binding: ToolbarBinding, isStackActive: @escaping () -> Bool) {
        self.binding = binding
        self.isStackActive = isStackActive
    }

    deinit {
        stopObserving?()
    }

    func attach(to controller: UIViewController) {
        guard !isClosed else { return }
        host = controller
        let counter = notificationCounter
        let stop = binding?.observe { [weak self] in
            counter.increment()
            if Thread.isMainThread {
                MainActor.assumeIsolated { self?.apply() }
            } else {
                DispatchQueue.main.async { self?.apply() }
            }
        }
        if isClosed {
            stop?()
            return
        }
        stopObserving = stop
        apply()
    }

    func close() {
        guard !isClosed else { return }
        isClosed = true
        needsApplyAgain = false
        let stop = stopObserving
        stopObserving = nil
        binding = nil
        appliedActions.removeAll()
        for slot in slots.values { slot.spinner.stopAnimating() }
        slots.removeAll()
        stop?()
    }

    private func apply() {
        guard !isClosed, isStackActive(), let host, let binding else { return }
        if isApplying {
            needsApplyAgain = true
            return
        }
        isApplying = true
        defer {
            isApplying = false
            if needsApplyAgain && !isClosed && isStackActive() {
                needsApplyAgain = false
                apply()
            }
        }
        // Only lifecycle closure stops bar updates; a covered or hidden-tab page still updates
        // its own navigationItem so its bar is current when it returns to view.
        let countBeforeRead = notificationCounter.read()
        let nextTitle = binding.readTitle()
        guard !isClosed, isStackActive() else { return }
        let actions = binding.readActions()
        guard !isClosed, isStackActive() else { return }
        if notificationCounter.read() != countBeforeRead {
            needsApplyAgain = true
        }
        if host.title != nextTitle {
            host.title = nextTitle
            guard !isClosed, isStackActive() else { return }
        }
        guard Self.isValidActionList(actions) else {
            appliedNotificationCount = countBeforeRead
            return
        }
        // Keep previous snapshots alive until after all bar writes finish so an action's deinit
        // retiring the stack cannot run mid-apply and be overwritten by this call.
        let retainedPrevious = appliedActions
        appliedActions = Dictionary(uniqueKeysWithValues: actions.map { ($0.key, $0) })
        appliedNotificationCount = countBeforeRead
        let keptKeys = Set(actions.map(\.key))
        for removedKey in slots.keys where !keptKeys.contains(removedKey) {
            slots.removeValue(forKey: removedKey)?.spinner.stopAnimating()
        }
        var orderedItems: [UIBarButtonItem] = []
        orderedItems.reserveCapacity(actions.count)
        for action in actions {
            let slot = slots[action.key] ?? makeSlot(key: action.key)
            slots[action.key] = slot
            configure(slot, with: action)
            orderedItems.append(slot.item)
        }
        // UIKit places rightBarButtonItems[0] at the trailing edge and later elements toward the leading edge.
        // Reversing keeps the visual leading-to-trailing order identical to the actions list.
        let barItems = Array(orderedItems.reversed())
        let current = host.navigationItem.rightBarButtonItems ?? []
        if current.count != barItems.count || zip(current, barItems).contains(where: { $0 !== $1 }) {
            host.navigationItem.rightBarButtonItems = barItems.isEmpty ? nil : barItems
        }
        withExtendedLifetime(retainedPrevious) {}
    }

    private static func isValidActionList(_ actions: [ToolbarActionSnapshot]) -> Bool {
        var seen: Set<[UInt16]> = []
        seen.reserveCapacity(actions.count)
        for action in actions {
            if isBlankLabel(action.label) {
                return false
            }
            if !seen.insert(action.key).inserted {
                return false
            }
        }
        return true
    }

    private static func isBlankLabel(_ label: String) -> Bool {
        // Matches Kotlin's Char.isWhitespace() / String.isBlank(): Unicode space/line/paragraph separators
        // plus ASCII control whitespace U+0009..U+000D and U+001C..U+001F.
        label.unicodeScalars.allSatisfy { scalar in
            switch scalar.value {
            case 0x0009...0x000D, 0x001C...0x001F:
                return true
            default:
                switch scalar.properties.generalCategory {
                case .spaceSeparator, .lineSeparator, .paragraphSeparator:
                    return true
                default:
                    return false
                }
            }
        }
    }

    private func isVisible(_ host: UIViewController) -> Bool {
        guard host.parent != nil,
              let nav = host.navigationController,
              nav.topViewController === host,
              nav.transitionCoordinator == nil,
              let view = host.viewIfLoaded,
              view.window != nil,
              !view.isHidden,
              view.alpha > 0 else { return false }
        if let tabBar = nav.tabBarController, let selected = tabBar.selectedViewController {
            if selected !== nav && !Self.isAncestor(selected, of: nav) {
                return false
            }
        }
        var ancestor: UIView? = view.superview
        while let current = ancestor {
            if current.isHidden || current.alpha <= 0 { return false }
            ancestor = current.superview
        }
        return true
    }

    private static func isAncestor(_ candidate: UIViewController, of descendant: UIViewController) -> Bool {
        var current = descendant.parent
        while let parent = current {
            if parent === candidate { return true }
            current = parent.parent
        }
        return false
    }

    private func makeSlot(key: [UInt16]) -> ActionSlot {
        ActionSlot(key: key) { [weak self] slot in
            guard let self, !self.isClosed, self.isStackActive(), !self.isApplying, self.slots[slot.key] === slot,
                  let applied = self.appliedActions[slot.key], applied.enabled && !applied.busy,
                  let binding = self.binding,
                  let host = self.host, self.isVisible(host) else { return }
            let expectedCount = self.appliedNotificationCount
            guard self.notificationCounter.read() == expectedCount else { return }
            let liveActions = binding.readActions()
            guard !self.isClosed, self.isStackActive(), !self.isApplying,
                  self.slots[slot.key] === slot,
                  let liveHost = self.host, liveHost === host, self.isVisible(liveHost) else { return }
            let action: ToolbarActionSnapshot?
            if Self.isValidActionList(liveActions) {
                guard let live = liveActions.first(where: { $0.key == slot.key }),
                      live.matchesApplied(applied) else { return }
                action = applied
            } else {
                action = applied
            }
            guard let action, action.enabled && !action.busy,
                  self.notificationCounter.read() == expectedCount else { return }
            action.onClick()
        }
    }

    private func configure(_ slot: ActionSlot, with action: ToolbarActionSnapshot) {
        let item = slot.item!
        let symbol: UIImage? = action.systemImage.flatMap { name in
            name.isEmpty ? nil : UIImage(systemName: name)
        }
        if let symbol {
            item.image = symbol
            item.title = nil
        } else {
            item.image = nil
            item.title = action.label
        }
        if action.busy {
            item.isEnabled = false
            item.isAccessibilityElement = false
            item.accessibilityLabel = nil
            item.accessibilityValue = nil
            item.accessibilityTraits = [.button, .notEnabled]
            let spinner = slot.spinner
            spinner.isAccessibilityElement = false
            spinner.accessibilityElementsHidden = true
            let container = slot.busyContainer
            spinner.startAnimating()
            if item.customView !== container {
                item.customView = container
            }
            container.isEnabled = false
            container.isAccessibilityElement = true
            container.accessibilityLabel = action.label
            container.accessibilityValue = action.busyLabel
            container.accessibilityTraits = [.button, .notEnabled]
        } else {
            if item.customView != nil {
                slot.spinner.stopAnimating()
                slot.busyContainer.isAccessibilityElement = false
                slot.busyContainer.accessibilityLabel = nil
                slot.busyContainer.accessibilityValue = nil
                slot.busyContainer.accessibilityTraits = []
                item.customView = nil
            }
            item.isEnabled = action.enabled
            item.isAccessibilityElement = true
            item.accessibilityLabel = action.label
            item.accessibilityValue = nil
            item.accessibilityTraits = action.enabled ? [.button] : [.button, .notEnabled]
        }
    }
}
