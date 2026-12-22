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
        // Kotlin keeps this closure, so it must not keep the renderer.
        let connection = shell.connect { [weak self] in self?.apply() }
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
    private let content: UIViewController
    private let host: CobraNavigationHost
    private let connection: ShellTrialConnection
    private lazy var spinner = UIActivityIndicatorView(style: .medium)

    init(tab: ShellTrialTab, content: UIViewController, connection: ShellTrialConnection) {
        self.content = content
        self.connection = connection
        navigation = makeCobraNavigationController(root: content)
        host = CobraNavigationHost(
            identity: CobraNavigationHostIdentity(context: "shell-trial", mount: UUID().uuidString, tab: tab.id),
            navigationController: navigation,
            rootEntry: CobraNavigationEntry(id: tab.id, destination: tab.id, parentID: nil),
            makeController: { _ in nil }, onOutcome: { _ in }
        )
        showLegacyBarMaterial()
    }

    /// Before iOS 26 the bar turns clear unless a UIScrollView scrolls under it, and Compose has none.
    private func showLegacyBarMaterial() {
        let version = ProcessInfo.processInfo.operatingSystemVersion.majorVersion
        guard CobraTabBarRenderingMode.resolve(osMajorVersion: version) == .legacyUnifiedMaterial else { return }
        let appearance = UINavigationBarAppearance()
        appearance.configureWithDefaultBackground()
        navigation.navigationBar.standardAppearance = appearance
        navigation.navigationBar.scrollEdgeAppearance = appearance
    }

    func retire() { host.retire() }

    /// Changes values on the mounted controls, so the bar, its item and the page are never rebuilt.
    func apply(_ tab: ShellTrialTab) {
        content.navigationItem.title = tab.title
        guard let action = tab.action else { content.navigationItem.rightBarButtonItem = nil; return }
        let item = content.navigationItem.rightBarButtonItem ?? makeItem(tab: tab.id, action: action.state.id)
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
        content.navigationItem.rightBarButtonItem = item
        return item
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
                }), barVisible: true
            )
            // The Compose page owns its keyboard inset.
            .ignoresSafeArea(.keyboard)
        }
    }
}
