import CobraNavigation
import ReferenceShared
import SwiftUI
import UIKit

/// Shows the session's task steps on one native stack. The app decides whether a step may be left.
/// `CobraNavigationHost` runs each move and reports the step that is really visible, and only then
/// does the session's history change.
@MainActor
final class TaskNavigator: ObservableObject {
    @Published private(set) var isEditing: Bool
    let navigationController: UINavigationController

    private let state: ReferenceState
    private let session: Session
    private let identity: CobraNavigationHostIdentity
    private let permit = CobraSystemPopPermit()
    /// The step being pushed. Only the outcome of its own request may clear it.
    private var opening: (route: TaskRoute, request: CobraNavigationRequestIdentity)?
    private var refusedSwipe: (step: CobraNavigationEntryAddress, token: String)?

    private lazy var backGates = CobraSystemBackGateRegistry(
        onReleaseDeferredResponse: { [weak self] step, token in self?.swipeSettled(step, token: token, completed: true) },
        onCancelDeferredResponse: { [weak self] step, token in self?.swipeSettled(step, token: token, completed: false) }
    )
    private lazy var host = CobraNavigationHost(
        identity: identity,
        navigationController: navigationController,
        rootEntry: entry(for: session.routes()[0]),
        makeController: { [weak self] _ in self.flatMap { $0.opening.map(\.route).flatMap($0.makeController) } },
        onOutcome: { [weak self] in self?.apply($0) }
    )

    init(state: ReferenceState, session: Session) {
        self.state = state
        self.session = session
        identity = CobraNavigationHostIdentity(context: session.id, mount: UUID().uuidString, tab: "tasks")
        isEditing = session.routes().last?.form != nil
        let link = NavigatorLink()
        let list = ReferenceControllersKt.createTaskListController(session: session) { taskID in
            link.navigator?.open(Session.companion.DETAIL, taskID: taskID, from: session.routes()[0])
        }
        list.title = "Tasks"
        navigationController = UINavigationController(navigationBarClass: TaskNavigationBar.self, toolbarClass: nil)
        navigationController.viewControllers = [list]
        link.navigator = self
        (navigationController.navigationBar as? TaskNavigationBar)?.goBack = { [weak self] in self?.goBack() }
        showRemainingHistory()
    }

    func retire() {
        backGates.retire()
        host.retire()
    }

    // MARK: Moving between steps

    private func open(_ destination: String, taskID: String, from step: TaskRoute) {
        // A second tap can land while the first is still opening its step or after that step has opened,
        // or just after another tab was chosen. Nothing may open behind that tab.
        guard opening == nil, session.selectedTab == .tasks, let source = host.visibleEntry,
              source == address(of: step) else { return }
        let route = session.createRoute(destination: destination, taskId: taskID, parentId: source.entryID)
        push(route, from: source, animated: true)
    }

    private func push(_ route: TaskRoute, from source: CobraNavigationEntryAddress, animated: Bool) {
        let request = request(.push(entry(for: route)), from: source)
        opening = (route, request.identity)
        host.execute(request, animated: animated)
    }

    private func close(_ route: TaskRoute) {
        guard let parentID = route.parentId, host.visibleEntry == address(of: route) else { return }
        host.execute(request(.pop(parentID: parentID), from: address(of: route)))
    }

    private func request(_ operation: CobraNavigationOperation, from source: CobraNavigationEntryAddress) -> CobraNavigationRequest {
        CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: UUID().uuidString),
            operation: operation
        )
    }

    private func apply(_ outcome: CobraNavigationOutcome) {
        switch outcome {
        case .accepted:
            if opening?.route.form != nil { isEditing = true }
        case .committed(let request, let visible):
            _ = permit.consume(for: AnyHashable(request.source))
            let isRestoring = session.routes().contains { $0.id == opening?.route.id }
            if !isRestoring { session.settle(visibleId: visible.entryID, opened: opening?.route) }
            opening = nil
            updateAfterMove()
            showRemainingHistory()
        case .rejected(let request):
            // A request refused because a move is running must leave that move alone.
            if request == opening?.request { opening = nil }
        case .cancelled:
            opening = nil
            updateAfterMove()
        }
    }

    private func updateAfterMove() {
        let last = session.routes().last
        isEditing = last?.form != nil
        if let last, last.form?.isSaved == true { close(last) }
    }

    /// A rebuilt root starts at the list, then opens each step the session already holds.
    private func showRemainingHistory() {
        guard let source = host.visibleEntry else { return }
        let routes = session.routes()
        guard let shown = routes.firstIndex(where: { $0.id == source.entryID }), shown + 1 < routes.count else { return }
        push(routes[shown + 1], from: source, animated: false)
    }

    // MARK: Leaving a step

    private func goBack() {
        guard let route = session.routes().last, host.visibleEntry == address(of: route) else { return }
        if mayLeave(route, swipeToken: nil) { close(route) }
    }

    private func mayLeave(_ route: TaskRoute, swipeToken: String?) -> Bool {
        guard let form = route.form, !form.canLeave else { return true }
        if let swipeToken {
            refusedSwipe = (address(of: route), swipeToken)
        } else {
            form.askToDiscard()
        }
        return false
    }

    /// Ask only after the finger lifts, and only when the swipe would have gone back.
    private func swipeSettled(_ step: AnyHashable, token: String, completed: Bool) {
        guard let refused = refusedSwipe, AnyHashable(refused.step) == step, refused.token == token else { return }
        refusedSwipe = nil
        guard completed, host.visibleEntry == refused.step else { return }
        session.routes().last?.form?.askToDiscard()
    }

    /// The history follows a move only when it settles, so a form that is leaving is still in it.
    /// Its buttons do nothing then.
    private var isSettled: Bool { navigationController.transitionCoordinator == nil }

    private func save(_ form: TaskForm) {
        if isSettled { state.save(session: session, form: form) }
    }

    private func chooseDate(_ form: TaskForm) {
        if isSettled { form.chooseDate() }
    }

    // MARK: Screens

    private func makeController(_ route: TaskRoute) -> UIViewController? {
        guard let taskID = route.taskId else { return nil }
        let content: UIViewController
        if let form = route.form {
            content = ReferenceControllersKt.createEditTaskController(
                form: form,
                onSave: { [weak self] in self?.save(form) },
                onSaved: { [weak self] in self?.close(route) },
                onDiscard: { [weak self] in self?.close(route) },
                onChooseDate: { [weak self] in self?.chooseDate(form) }
            )
        } else {
            content = ReferenceControllersKt.createTaskDetailController(
                session: session, taskId: taskID,
                onEdit: { [weak self] in self?.open(Session.companion.EDIT, taskID: taskID, from: route) }
            )
        }
        let controller = UIHostingController(rootView:
            CobraControllerHost(factory: { content })
                .ignoresSafeArea()
                .background(CobraSystemBackBridge(
                    route: AnyHashable(address(of: route)),
                    registry: backGates,
                    requestOuterPop: { [weak self] token in self?.mayLeave(route, swipeToken: token) ?? false },
                    systemPopPermit: permit,
                    onAuthorisedBackButtonPop: { [weak self] in self?.close(route) }
                ).allowsHitTesting(false))
        )
        controller.title = route.form == nil ? "Task detail" : "Edit task"
        if route.form == nil { controller.navigationItem.backBarButtonItem = BackItemWithoutHistory(title: controller.title) }
        return controller
    }

    private func entry(for route: TaskRoute) -> CobraNavigationEntry {
        CobraNavigationEntry(id: route.id, destination: route.destination, parentID: route.parentId)
    }

    private func address(of route: TaskRoute) -> CobraNavigationEntryAddress {
        CobraNavigationEntryAddress(host: identity, entryID: route.id)
    }
}

/// The list is needed before the navigator is fully initialised, so its callback goes through this.
private final class NavigatorLink {
    weak var navigator: TaskNavigator?
}

/// Holding Back normally opens a list of earlier screens, which leaves a form without asking.
/// Without that list, holding Back does what a tap does. Like UIKit's own item here, it shows only the arrow.
private final class BackItemWithoutHistory: UIBarButtonItem {
    override var menu: UIMenu? {
        get { nil }
        set {}
    }

    convenience init(title: String?) {
        self.init(title: "", style: .plain, target: nil, action: nil)
        accessibilityLabel = title
    }
}

/// UIKit answers VoiceOver's escape gesture by going back without asking. Here it does what a tap on Back does.
private final class TaskNavigationBar: UINavigationBar {
    var goBack: () -> Void = {}

    override func accessibilityPerformEscape() -> Bool {
        guard backItem != nil else { return false }
        goBack()
        return true
    }
}
