import SwiftUI
import UIKit

/// One trailing button in a native iOS navigation bar described by `CobraStackToolbar`.
///
/// An app using Kotlin's `CobraToolbarAction` adds a one-line conformance:
/// `extension CobraToolbarAction: CobraStackToolbarAction {}`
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
/// `extension CobraToolbar: CobraStackToolbar {}`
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
        self.title = toolbar.title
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
        refusedSwipe = nil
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
        let pageController = StackPageController(page: page, bridge: bridge)
        livePages.add(pageController)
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

    init(page: CobraStackPage, bridge: CobraSystemBackBridgeController?) {
        content = page.controller
        self.bridge = bridge
        toolbar = page.toolbar.map(StackPageToolbar.init(binding:))
        super.init(nibName: nil, bundle: nil)
        if let toolbar {
            toolbar.attach(to: self)
        } else {
            title = page.title
        }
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

struct ActionKey: Hashable {
    let bridgedUTF16: [UInt16]
    let rawObjCUTF16: [UInt16]?
}

struct ToolbarActionSnapshot {
    let key: ActionKey
    let label: String
    let systemImage: String?
    let enabled: Bool
    let busy: Bool
    let busyLabel: String?
    let onClick: () -> Void
}

final class ToolbarBinding {
    private static let idSelector = NSSelectorFromString("id")

    let readTitle: () -> String
    let readActions: () -> [ToolbarActionSnapshot]
    let observe: (@escaping () -> Void) -> () -> Void

    init<Toolbar: CobraStackToolbar>(_ toolbar: Toolbar) {
        readTitle = { toolbar.title }
        readActions = {
            toolbar.actions.map {
                ToolbarActionSnapshot(
                    key: Self.actionKey(of: $0),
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

    /// Combines the Swift protocol `id` UTF-16 units with the raw Objective-C `NSString` UTF-16 units when
    /// `raw as String == action.id` (such as Kotlin `CobraToolbarAction`), keeping both distinct Swift IDs and
    /// distinct unpaired-surrogate Objective-C IDs separate.
    private static func actionKey<Action: CobraStackToolbarAction>(of action: Action) -> ActionKey {
        let bridged = Array(action.id.utf16)
        let rawObjC: [UInt16]?
        if let object = action as? NSObject,
           object.responds(to: idSelector),
           let raw = object.perform(idSelector)?.takeUnretainedValue() as? NSString,
           (raw as String) == action.id {
            rawObjC = (0..<raw.length).map { raw.character(at: $0) }
        } else {
            rawObjC = nil
        }
        return ActionKey(bridgedUTF16: bridged, rawObjCUTF16: rawObjC)
    }
}

@MainActor
private final class StackPageToolbar {
    private final class ActionSlot {
        let key: ActionKey
        var item: UIBarButtonItem!
        lazy var spinner: UIActivityIndicatorView = {
            let indicator = UIActivityIndicatorView(style: .medium)
            indicator.isAccessibilityElement = true
            indicator.sizeToFit()
            return indicator
        }()

        init(key: ActionKey, onTap: @escaping (ActionSlot) -> Void) {
            self.key = key
            item = UIBarButtonItem(primaryAction: UIAction { [weak self] _ in
                guard let self else { return }
                onTap(self)
            })
        }
    }

    private weak var host: UIViewController?
    private var binding: ToolbarBinding?
    private var stopObserving: (() -> Void)?
    private var isClosed = false
    private var slots: [ActionKey: ActionSlot] = [:]

    init(binding: ToolbarBinding) {
        self.binding = binding
    }

    deinit {
        stopObserving?()
    }

    func attach(to controller: UIViewController) {
        host = controller
        apply()
        stopObserving = binding?.observe { [weak self] in
            if Thread.isMainThread {
                MainActor.assumeIsolated { self?.apply() }
            } else {
                DispatchQueue.main.async { self?.apply() }
            }
        }
    }

    func close() {
        guard !isClosed else { return }
        isClosed = true
        let stop = stopObserving
        stopObserving = nil
        binding = nil
        for slot in slots.values { slot.spinner.stopAnimating() }
        slots.removeAll()
        stop?()
    }

    private func apply() {
        guard !isClosed, let host, let binding else { return }
        let nextTitle = binding.readTitle()
        if host.title != nextTitle {
            host.title = nextTitle
        }
        let actions = binding.readActions()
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
    }

    private func makeSlot(key: ActionKey) -> ActionSlot {
        ActionSlot(key: key) { [weak self] slot in
            guard let self, !self.isClosed, self.slots[slot.key] === slot, let binding = self.binding,
                  let host = self.host, host.parent != nil,
                  host.navigationController?.viewControllers.contains(host) == true else { return }
            guard let action = binding.readActions().first(where: { $0.key == slot.key }) else { return }
            guard action.enabled && !action.busy else { return }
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
        item.isAccessibilityElement = true
        item.accessibilityLabel = action.label
        if action.busy {
            item.isEnabled = false
            item.accessibilityValue = action.busyLabel
            item.accessibilityTraits = [.button, .notEnabled]
            let spinner = slot.spinner
            spinner.isAccessibilityElement = true
            spinner.accessibilityLabel = action.label
            spinner.accessibilityValue = action.busyLabel
            spinner.accessibilityTraits = [.button, .notEnabled]
            spinner.sizeToFit()
            spinner.startAnimating()
            if item.customView !== spinner {
                item.customView = spinner
            }
        } else {
            if item.customView != nil {
                slot.spinner.stopAnimating()
                item.customView = nil
            }
            item.isEnabled = action.enabled
            item.accessibilityValue = nil
            item.accessibilityTraits = action.enabled ? [.button] : [.button, .notEnabled]
        }
    }
}
