import CobraNavigation
import PackagingSample
import SwiftUI
import UIKit

/// Recipes beside the open recipe. Both are Compose pages, and a recipe with a comment asks before it closes.
@MainActor
final class ListDetailScene {
    static let launchArgument = "--list-detail"
    /// Adds a button that makes the window narrow and wide again.
    static let widthArgument = "--changes-width"
    static let longListArgument = "--long-list"
    /// Makes the page above a recipe ask before it closes, too.
    static let guardedHistoryArgument = "--guarded-history"

    private let identity = CobraNavigationHostIdentity(context: "recipes", mount: UUID().uuidString)
    private let selection = ListDetailSelection()
    private let permit = CobraSystemPopPermit()
    private let registry = CobraSystemBackGateRegistry(
        onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
    )
    private var comments: [String: String] = [:]

    private(set) lazy var host = CobraListDetailHost(
        identity: identity,
        list: makeList(),
        listEntry: CobraNavigationEntry(id: "recipes", destination: "Recipes", parentID: nil),
        emptyDetail: makePage(ListDetailPagesKt.createNoRecipe(), title: ""),
        makeController: { [weak self] in self?.makePage($0) },
        mayLeaveDetail: { [weak self] _, answer in self?.confirmLeaving(answer) },
        onSelectionChange: { [weak self] entry in
            self?.comments = [:]
            self?.selection.recipe = entry?.destination
        }
    )

    private(set) lazy var controller: UIViewController = ProcessInfo.processInfo.arguments.contains(Self.widthArgument)
        ? ChangingWidthController(content: host.splitViewController) : host.splitViewController

    func retire() {
        registry.retire()
        host.retire()
    }

    private func makeList() -> UIViewController {
        makePage(ListDetailPagesKt.createRecipeList(
            selection: selection, isLong: ProcessInfo.processInfo.arguments.contains(Self.longListArgument)
        ) { [weak self] recipe in
            self?.host.select(recipe)
        }, title: "Recipes")
    }

    private func makePage(_ entry: CobraNavigationEntry) -> UIViewController {
        let address = CobraNavigationEntryAddress(host: identity, entryID: entry.id)
        if entry.destination == "Earlier versions" {
            let isGuarded = ProcessInfo.processInfo.arguments.contains(Self.guardedHistoryArgument)
            return makePage(
                ListDetailPagesKt.createRecipeHistory(recipe: host.selection?.destination ?? ""), title: entry.destination,
                bridge: isGuarded ? makeBridge(address, parentID: entry.parentID) : nil
            )
        }
        let content = ListDetailPagesKt.createRecipeDetail(
            recipe: entry.destination,
            onComment: { [weak self] in self?.comments[entry.id] = $0 },
            onOpenHistory: { [weak self] in
                self?.execute(.push(CobraNavigationEntry(
                    id: UUID().uuidString, destination: "Earlier versions", parentID: entry.id
                )), from: address)
            }
        )
        return makePage(content, title: entry.destination, bridge: makeBridge(address, parentID: "recipes"))
    }

    private func makeBridge(_ address: CobraNavigationEntryAddress, parentID: String?) -> CobraSystemBackBridge? {
        guard let parentID else { return nil }
        let close = { [weak self] in self?.execute(.pop(parentID: parentID), from: address) }
        return CobraSystemBackBridge(
            route: AnyHashable(address), registry: registry,
            requestOuterPop: { [weak self] _ in
                guard let self, hasComment else { return true }
                confirmLeaving { if $0 { close() } }
                return false
            },
            systemPopPermit: permit, onAuthorisedBackButtonPop: { close() }
        )
    }

    private func makePage(
        _ content: UIViewController, title: String, bridge: CobraSystemBackBridge? = nil
    ) -> UIViewController {
        let page = UIHostingController(rootView: CobraControllerHost(factory: { content })
            // Compose moves its own text field above the keyboard.
            .ignoresSafeArea(.keyboard)
            .background { if let bridge { bridge.allowsHitTesting(false) } }
            // Also under the bars, where UIKit shows its own colour in the list's column.
            .background(Color(.systemBackground).ignoresSafeArea()))
        page.title = title
        return page
    }

    private func execute(_ operation: CobraNavigationOperation, from source: CobraNavigationEntryAddress) {
        host.navigation.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: UUID().uuidString), operation: operation
        ))
    }

    private var hasComment: Bool { comments.values.contains { !$0.isEmpty } }

    private func confirmLeaving(_ answer: @escaping @MainActor (Bool) -> Void) {
        guard hasComment else { return answer(true) }
        let question = UIAlertController(
            title: "Discard your comment?", message: "It has not been saved.", preferredStyle: .alert
        )
        question.addAction(UIAlertAction(title: "Keep editing", style: .cancel) { _ in answer(false) })
        question.addAction(UIAlertAction(title: "Discard", style: .destructive) { _ in answer(true) })
        controller.present(question, animated: true)
    }
}

private final class ChangingWidthController: UIViewController {
    private let content: UIViewController
    private lazy var narrowWidth = content.view.widthAnchor.constraint(equalToConstant: 375)
    private lazy var fullWidth = content.view.trailingAnchor.constraint(equalTo: view.trailingAnchor)

    init(content: UIViewController) {
        self.content = content
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .secondarySystemBackground
        addChild(content)
        view.addSubview(content.view)
        let button = UIButton(type: .system, primaryAction: UIAction(title: "Change width") { [weak self] _ in self?.change() })
        view.addSubview(button)
        content.view.translatesAutoresizingMaskIntoConstraints = false
        button.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            content.view.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            content.view.topAnchor.constraint(equalTo: view.topAnchor),
            content.view.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            fullWidth,
            button.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -16),
            // Clear of the keyboard and its bar.
            button.centerYAnchor.constraint(equalTo: view.centerYAnchor)
        ])
        content.didMove(toParent: self)
    }

    private func change() {
        let narrow = fullWidth.isActive
        fullWidth.isActive = !narrow
        narrowWidth.isActive = narrow
        setOverrideTraitCollection(narrow ? UITraitCollection(horizontalSizeClass: .compact) : nil, forChild: content)
    }
}
