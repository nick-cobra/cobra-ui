import CobraNavigation
import PackagingSample
import SwiftUI
import UIKit

/// Draws the shell that Kotlin describes. It holds no titles, badges or action states of its own.
@MainActor
final class ShellTrialScene {
    static let launchArgument = "--shell-trial"
    static let solidArgument = "--shell-trial-solid"

    let demo: ShellTrialDemo
    let controller: UIViewController
    private let renderer: ShellTrialRenderer

    convenience init() {
        self.init(demo: ShellTrialDemo(
            solidBackground: ProcessInfo.processInfo.arguments.contains(Self.solidArgument)
        ))
    }

    init(demo: ShellTrialDemo) {
        let renderer = ShellTrialRenderer(shell: demo.shell) {
            ShellTrialPagesKt.createShellTrialPage(demo: demo, tabId: $0)
        }
        self.demo = demo
        self.renderer = renderer
        controller = UIHostingController(rootView: ShellTrialTabs(renderer: renderer))
    }

    func retire() { renderer.retire() }
}

@MainActor
private final class ShellTrialRenderer: ObservableObject {
    @Published private(set) var tabs: [CobraTabDescriptor<String>] = []
    @Published private(set) var selectedTab = ""
    private(set) var pages: [String: ShellTrialPage] = [:]
    private var connection: ShellTrialConnection?

    init(shell: ShellTrialShell, makeContent: (String) -> UIViewController) {
        // Kotlin keeps these closures, so they must not keep the renderer.
        let connection = shell.connect(
            onChange: { [weak self] in self?.apply() },
            onScroll: { [weak self] tab, offset, range in
                self?.pages[tab]?.mirrorScroll(offset: offset.doubleValue, range: range.doubleValue)
            }
        )
        self.connection = connection
        for tab in shell.description_.tabs {
            pages[tab.id] = ShellTrialPage(tab: tab, content: makeContent(tab.id), connection: connection)
        }
        apply()
    }

    func select(_ id: String) { connection?.select(tabId: id) }

    func retire() {
        connection?.close()
        connection = nil
        pages.values.forEach { $0.retire() }
        pages.removeAll()
    }

    private func apply() {
        guard let description = connection?.description_ else { return }
        selectedTab = description.selectedTab
        tabs = description.tabs.map {
            CobraTabDescriptor(id: $0.id, title: $0.label, systemImage: $0.systemImage, badge: Int($0.badge))
        }
        for tab in description.tabs { pages[tab.id]?.apply(tab) }
    }
}

@MainActor
private final class ShellTrialPage {
    let navigation: UINavigationController
    private let root: ShellTrialPageRoot
    private let host: CobraNavigationHost
    private let connection: ShellTrialConnection
    private var shownAction: NavigationActionId?
    private lazy var spinner = UIActivityIndicatorView(style: .medium)

    init(tab: ShellTrialTab, content: UIViewController, connection: ShellTrialConnection) {
        self.connection = connection
        root = ShellTrialPageRoot(content: content)
        navigation = makeCobraNavigationController(root: root)
        host = CobraNavigationHost(
            identity: CobraNavigationHostIdentity(context: "shell-trial", mount: UUID().uuidString, tab: tab.id),
            navigationController: navigation,
            rootEntry: CobraNavigationEntry(id: tab.id, destination: tab.id, parentID: nil),
            makeController: { _ in nil }, onOutcome: { _ in }
        )
    }

    func retire() { host.retire() }

    func mirrorScroll(offset: Double, range: Double) { root.mirrorScroll(offset: offset, range: range) }

    /// Changes values on the mounted controls, so a change of state never rebuilds the bar, its button or the page.
    func apply(_ tab: ShellTrialTab) {
        root.navigationItem.title = tab.title
        // A button keeps its action's ID, so another action gets another button.
        if shownAction != tab.action?.state.id { root.navigationItem.rightBarButtonItem = nil }
        shownAction = tab.action?.state.id
        guard let action = tab.action else { return }
        let item = root.navigationItem.rightBarButtonItem ?? makeItem(tab: tab.id, action: action.state.id)
        item.title = action.state.label
        item.isEnabled = action.state.enabled && !action.state.busy
        item.customView = action.state.busy ? spinner : nil
        spinner.accessibilityLabel = action.state.label
        spinner.accessibilityValue = action.busyValue
        if action.state.busy { spinner.startAnimating() } else { spinner.stopAnimating() }
    }

    private func makeItem(tab: String, action: NavigationActionId) -> UIBarButtonItem {
        let item = UIBarButtonItem(primaryAction: UIAction { [weak self] _ in
            self?.connection.invoke(tabId: tab, actionId: action)
        })
        root.navigationItem.rightBarButtonItem = item
        return item
    }
}

/// UIKit draws bar material over content only inside a UIScrollView, and Compose scrolls without one.
/// This one never scrolls the page. It holds the page still and repeats the offset that Compose reports.
@MainActor
private final class ShellTrialPageRoot: UIViewController {
    private let content: UIViewController
    private let scrollView = UIScrollView()
    private var offset = 0.0
    private var range = 0.0

    init(content: UIViewController) {
        self.content = content
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Created in code only") }

    override func viewDidLoad() {
        super.viewDidLoad()
        scrollView.isScrollEnabled = false
        scrollView.scrollsToTop = false
        scrollView.delaysContentTouches = false
        scrollView.showsVerticalScrollIndicator = false
        scrollView.contentInsetAdjustmentBehavior = .always
        scrollView.frame = view.bounds
        scrollView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(scrollView)
        addChild(content)
        scrollView.addSubview(content.view)
        content.didMove(toParent: self)
        setContentScrollView(scrollView)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        applyScroll()
    }

    func mirrorScroll(offset: Double, range: Double) {
        self.offset = offset
        self.range = range
        applyScroll()
    }

    private func applyScroll() {
        let inset = scrollView.adjustedContentInset
        scrollView.contentSize = CGSize(
            width: scrollView.bounds.width,
            height: max(0, scrollView.bounds.height - inset.top - inset.bottom + range)
        )
        scrollView.contentOffset = CGPoint(x: 0, y: offset - inset.top)
        // Moving the bounds must not move the page.
        content.view.frame = scrollView.bounds
    }
}

private struct ShellTrialTabs: View {
    @ObservedObject var renderer: ShellTrialRenderer

    var body: some View {
        CobraTabHost(
            selection: Binding(get: { renderer.selectedTab }, set: { renderer.select($0) }), tabs: renderer.tabs
        ) { id in
            CobraTabContent(
                CobraControllerHost(factory: { [weak renderer] in
                    renderer?.pages[id]?.navigation ?? UIViewController()
                })
                // The Compose page owns its insets. Ignoring only the keyboard here would end the page
                // above the tab bar while typing.
                .ignoresSafeArea(),
                barVisible: true
            )
        }
    }
}
