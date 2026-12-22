import CobraNavigation
import PackagingSample
import SwiftUI
import UIKit

@MainActor
public final class PackagingScene {
    public lazy var navigationController: UINavigationController = makeCobraNavigationController(root: makeRoot())
    public let tasks = PackagingTaskState()
    public lazy var gallery = PackagingGalleryState(tasks: tasks)
    private let tabSelection = PackagingTabSelection()
    private weak var currentShell: UIViewController?
    private var systemGestureEvidence: PackagingSystemGestureEvidence?
    private lazy var tabsController = UIHostingController(rootView:
        PackagingTabs(tasks: navigationController, gallery: galleryController, selection: tabSelection)
    )
    public var selectedTab: String {
        get { tabSelection.value }
        set {
            precondition(["gallery", "tasks"].contains(newValue), "Unknown sample tab")
            tabSelection.value = newValue
        }
    }

    public func makeShellController() -> UIViewController {
        // One native tab owner lives with the scene, independently of an outer view mount.
        let content = tabsController
        if ProcessInfo.processInfo.arguments.contains("--observe-back-gesture"), systemGestureEvidence == nil {
            systemGestureEvidence = PackagingSystemGestureEvidence(navigationController)
        }
        if content.parent != nil {
            content.willMove(toParent: nil)
            content.view.removeFromSuperview()
            content.removeFromParent()
        }
        let shell = UIViewController()
        shell.view.backgroundColor = .systemBackground
        shell.addChild(content)
        shell.view.addSubview(content.view)
        content.view.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            content.view.leadingAnchor.constraint(equalTo: shell.view.leadingAnchor),
            content.view.trailingAnchor.constraint(equalTo: shell.view.trailingAnchor),
            content.view.topAnchor.constraint(equalTo: shell.view.topAnchor),
            content.view.bottomAnchor.constraint(equalTo: shell.view.bottomAnchor)
        ])
        content.didMove(toParent: shell)
        currentShell = shell
        updateAppearance()
        return shell
    }

    private func updateAppearance() {
        currentShell?.overrideUserInterfaceStyle = gallery.appearance == "Light" ? .light
            : gallery.appearance == "Dark" ? .dark : .unspecified
    }
    public lazy var galleryController: UIViewController = PackagingControllersKt.createPackagingGalleryController(
        state: gallery,
        onAppearanceChanged: { [weak self] in
            guard let self else { return }
            updateAppearance()
        },
        onTaskRemoved: { [weak self] in
            guard let self, let taskID = navigationController.topViewController?.restorationIdentifier,
                  !tasks.contains(taskId: taskID) else { return }
            navigationController.popToRootViewController(animated: false)
            drafts = drafts.filter { self.tasks.contains(taskId: $0.value.taskId) }
        }
    )
    public private(set) var outcomes: [CobraNavigationOutcome] = []
    private let identity = CobraNavigationHostIdentity(context: "local-tasks", mount: UUID().uuidString, tab: "tasks")
    private var retired = false
    // Hidden tabs stay composed, so the Tasks list and the Gallery each own the confirmation they present.
    private lazy var confirmation = PackagingConfirmationState(tasks: tasks)
    private let permit = CobraSystemPopPermit()
    private var drafts: [String: PackagingTaskDraft] = [:]
    private var deferred: (entry: CobraNavigationEntryAddress, token: String)?
    private var observedGestureCancellations = 0
    private lazy var registry = CobraSystemBackGateRegistry(
        onReleaseDeferredResponse: { [weak self] entry, token in self?.release(entry, token: token) },
        onCancelDeferredResponse: { [weak self] entry, token in self?.cancel(entry, token: token) }
    )
    private lazy var host = CobraNavigationHost(
        identity: identity, navigationController: navigationController,
        rootEntry: CobraNavigationEntry(id: "tasks", destination: "list", parentID: nil),
        makeController: { [weak self] in self?.makeDestination($0) },
        onOutcome: { [weak self] outcome in
            guard let self else { return }
            outcomes.append(outcome)
            if case .committed(let request, _) = outcome {
                _ = permit.consume(for: AnyHashable(request.source))
                drafts.removeValue(forKey: request.source.entryID)
            }
        }
    )

    public init() {}

    public func openTask(id: String) {
        guard !retired, let source = host.visibleEntry else { return }
        execute(source: source, operation: .push(CobraNavigationEntry(
            id: "detail-\(UUID().uuidString)", destination: "detail/\(id)", parentID: source.entryID
        )))
    }

    public func showConfirmation() {
        guard !retired else { return }
        confirmation.visible = true
    }

    public func retire() {
        guard !retired else { return }
        retired = true
        deferred = nil
        registry.retire()
        host.retire()
        drafts.removeAll()
    }

    private func execute(source: CobraNavigationEntryAddress, operation: CobraNavigationOperation) {
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: UUID().uuidString),
            operation: operation
        ), animated: false)
    }

    private func makeRoot() -> UIViewController {
        let root = PackagingControllersKt.createPackagingTaskListController(
            tasks: tasks, confirmation: confirmation, menus: gallery.menus,
            onOpenTask: { [weak self] id in self?.openTask(id: id) }
        )
        root.title = "tasks"
        root.navigationItem.backButtonTitle = "Back"
        return root
    }

    private func makeDestination(_ entry: CobraNavigationEntry) -> UIViewController? {
        let parts = entry.destination.split(separator: "/", maxSplits: 1).map(String.init)
        guard parts.count == 2, ["detail", "editor"].contains(parts[0]) else { return nil }
        let taskID = parts[1]
        let address = CobraNavigationEntryAddress(host: identity, entryID: entry.id)
        let draft = parts[0] == "editor" ? tasks.draft(taskId: taskID) : nil
        if let draft { drafts[entry.id] = draft }
        weak var owner: UIViewController?
        let content = PackagingControllersKt.createPackagingTaskController(
            taskId: taskID, tasks: tasks, draft: draft,
            onEdit: { [weak self] in self?.edit(taskID, from: address) },
            onSave: { [weak self] in self?.save(entry, address: address) },
            onDiscard: { [weak self] in self?.discard(entry, address: address) },
            onDraftChange: { owner?.navigationItem.rightBarButtonItem?.isEnabled = draft?.canSave == true }
        )
        let destination = UIHostingController(rootView:
            CobraControllerHost(factory: { content })
                // Compose owns this form's IME padding; SwiftUI must not subtract it again.
                .ignoresSafeArea(.keyboard)
                .background(CobraSystemBackBridge(
                    route: AnyHashable(address), registry: registry,
                    requestOuterPop: { [weak self] token in self?.allowsExit(address, token: token) == true },
                    systemPopPermit: permit,
                    onAuthorisedBackButtonPop: { [weak self] in self?.pop(entry, address: address) }
                ).allowsHitTesting(false))
        )
        owner = destination
        destination.restorationIdentifier = taskID
        destination.navigationItem.backButtonTitle = draft == nil ? "Cancel" : "Back"
        destination.title = draft == nil ? taskID : "Edit task"
        destination.navigationItem.title = draft == nil ? "Task detail" : "Edit task"
        if let draft {
            destination.navigationItem.rightBarButtonItem = UIBarButtonItem(
                title: "Save", primaryAction: UIAction { [weak self] _ in self?.save(entry, address: address) }
            )
            destination.navigationItem.rightBarButtonItem?.isEnabled = draft.canSave
        }
        return destination
    }

    private func edit(_ taskID: String, from source: CobraNavigationEntryAddress) {
        execute(source: source, operation: .push(CobraNavigationEntry(
            id: "editor-\(UUID().uuidString)", destination: "editor/\(taskID)", parentID: source.entryID
        )))
    }

    private func allowsExit(_ address: CobraNavigationEntryAddress, token: String?) -> Bool {
        guard host.visibleEntry == address else { return false }
        guard let draft = drafts[address.entryID] else { return true }
        let consumedChild = draft.childOpen
        let allowed = draft.requestExit(tasks: tasks, deferred: token != nil)
        if let token, !allowed, !consumedChild, !draft.exitHeld, draft.isDirty(tasks: tasks) {
            deferred = (address, token)
        }
        return allowed
    }

    private func pop(_ entry: CobraNavigationEntry, address: CobraNavigationEntryAddress) {
        guard let parent = entry.parentID else { return }
        execute(source: address, operation: .pop(parentID: parent))
    }

    private func save(_ entry: CobraNavigationEntry, address: CobraNavigationEntryAddress) {
        guard host.visibleEntry == address, let draft = drafts[entry.id], tasks.save(draft: draft) else { return }
        if !draft.exitHeld && !draft.childOpen { pop(entry, address: address) }
    }

    private func discard(_ entry: CobraNavigationEntry, address: CobraNavigationEntryAddress) {
        guard host.visibleEntry == address, let draft = drafts[entry.id], !draft.exitHeld, !draft.childOpen else { return }
        draft.confirmExit = false
        pop(entry, address: address)
    }

    private func release(_ entry: AnyHashable, token: String) {
        guard let address = entry.base as? CobraNavigationEntryAddress,
              deferred?.entry == address, deferred?.token == token else { return }
        deferred = nil
        guard host.visibleEntry == address else { return }
        drafts[address.entryID]?.releaseDeferredExit(tasks: tasks)
    }

    private func cancel(_ entry: AnyHashable, token: String) {
        guard let address = entry.base as? CobraNavigationEntryAddress,
              deferred?.entry == address, deferred?.token == token else { return }
        deferred = nil
        if ProcessInfo.processInfo.arguments.contains("--observe-back-gesture") {
            observedGestureCancellations += 1
            navigationController.navigationBar.accessibilityValue =
                "gesture-cancelled:\(address.entryID):\(observedGestureCancellations)"
        }
    }
}

@MainActor
private final class PackagingSystemGestureEvidence: NSObject {
    private weak var navigationController: UINavigationController?

    init(_ navigationController: UINavigationController) {
        self.navigationController = navigationController
        super.init()
        _ = navigationController.view
        navigationController.interactivePopGestureRecognizer?.addTarget(self, action: #selector(changed(_:)))
        if #available(iOS 26.0, *) {
            navigationController.interactiveContentPopGestureRecognizer?.addTarget(self, action: #selector(changed(_:)))
        }
    }

    @objc private func changed(_ recognizer: UIGestureRecognizer) {
        guard recognizer.state == .ended,
              let navigationController,
              let coordinator = navigationController.transitionCoordinator else { return }
        coordinator.animate(alongsideTransition: nil) { [weak navigationController] context in
            navigationController?.navigationBar.accessibilityValue = context.isCancelled
                ? "native-transition-cancelled" : "native-transition-completed"
        }
    }
}

@MainActor
private struct PackagingTabs: View {
    weak var tasks: UIViewController?
    weak var gallery: UIViewController?
    @ObservedObject var selection: PackagingTabSelection

    var body: some View {
        CobraTabHost(selection: $selection.value, tabs: [
            CobraTabDescriptor(id: "gallery", title: "Gallery", systemImage: "square.grid.2x2"),
            CobraTabDescriptor(id: "tasks", title: "Tasks", systemImage: "checklist")
        ]) { tab in
            CobraTabContent(
                CobraControllerHost(factory: { [weak gallery, weak tasks] in
                    // The scene owns these retained roots; UIKit's representable factory must not.
                    guard let controller = tab == "gallery" ? gallery : tasks else {
                        preconditionFailure("A mounted sample requires its scene-owned roots")
                    }
                    return controller
                }),
                barVisible: true
            )
            // This sample's Compose editor owns its IME padding; do not shrink the tab host before Compose.
            .ignoresSafeArea(.keyboard)
        }
    }
}

@MainActor
private final class PackagingTabSelection: ObservableObject {
    @Published var value = "gallery"
}
