import SwiftUI
import UIKit

/// One page of `CobraTabStacks`.
@MainActor
public struct CobraStackPage {
    let title: String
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
        return StackPageController(page: page, bridge: bridge)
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

/// Holds the app's controller and the Back bridge of its page.
private final class StackPageController: UIViewController {
    private let content: UIViewController
    private let bridge: CobraSystemBackBridgeController?

    init(page: CobraStackPage, bridge: CobraSystemBackBridgeController?) {
        content = page.controller
        self.bridge = bridge
        super.init(nibName: nil, bundle: nil)
        title = page.title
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
        if parent == nil { bridge?.invalidate() }
    }

    override var childForStatusBarStyle: UIViewController? { content }
    override var childForStatusBarHidden: UIViewController? { content }
    override var childForHomeIndicatorAutoHidden: UIViewController? { content }
}
