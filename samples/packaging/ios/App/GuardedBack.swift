import CobraNavigation
import SwiftUI
import UIKit

/// Lists > Tasks > Form > Details > Notes on one native stack. Only the form has a Back bridge, and its buttons decide
/// what Back may do.
@MainActor
final class GuardedBackScene {
    static let launchArgument = "--guarded-back"
    static let childArgument = "--child-bridge"
    static let noBridgeArgument = "--no-bridge"

    let state = GuardedBackState()
    private(set) var isReady = false
    private let permit = CobraSystemPopPermit()
    private let identity = CobraNavigationHostIdentity(context: "guarded-back", mount: UUID().uuidString)
    private(set) lazy var registry = CobraSystemBackGateRegistry(
        onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
    )
    private lazy var host = CobraNavigationHost(
        identity: identity, navigationController: controller,
        rootEntry: CobraNavigationEntry(id: "Lists", destination: "Lists", parentID: nil),
        makeController: { [weak self] in self?.makePage($0.id) },
        onOutcome: { [weak self] in self?.record($0) }
    )
    private(set) lazy var controller = makeCobraNavigationController(root: makePage("Lists"))
    private weak var form: UIViewController?

    init(usesChildBridge: Bool = ProcessInfo.processInfo.arguments.contains(childArgument)) {
        state.usesChildBridge = usesChildBridge
        state.hasBridge = !ProcessInfo.processInfo.arguments.contains(Self.noBridgeArgument)
        open("Tasks", from: "Lists")
    }

    func retire() {
        registry.retire()
        host.retire()
    }

    private func open(_ id: String, from parent: String) {
        execute(.push(CobraNavigationEntry(id: id, destination: id, parentID: parent)), from: parent)
    }

    private func execute(_ operation: CobraNavigationOperation, from source: String) {
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: source), operationID: UUID().uuidString
            ), operation: operation
        ), animated: false)
    }

    private func record(_ outcome: CobraNavigationOutcome) {
        guard isReady else {
            // The host runs one move at a time.
            guard case .committed(_, let visible) = outcome else { return }
            if visible.entryID == "Tasks" { open("Form", from: "Tasks") } else { isReady = true }
            return
        }
        switch outcome {
        case .accepted: state.outcomes.append("accepted")
        case .committed(_, let visible): state.outcomes.append("committed \(visible.entryID)")
        case .cancelled: state.outcomes.append("cancelled")
        case .rejected: state.outcomes.append("rejected")
        }
    }

    private func removeBridge() {
        state.hasBridge = false
        // iOS 18 does not update a page that another one covers until its view is in the window again.
        guard let page = form?.view, page.window == nil else { return }
        // The page stays in the container that UIKit may keep it in.
        var detached: UIView = page
        while let parent = detached.superview { detached = parent }
        controller.view.insertSubview(detached, at: 0)
        page.layoutIfNeeded()
        detached.removeFromSuperview()
    }

    private func makePage(_ id: String) -> UIViewController {
        let page = UIHostingController(rootView: GuardedBackPage(
            state: state, id: id, registry: registry, permit: permit,
            goBack: { [weak self] in self?.execute(.pop(parentID: "Tasks"), from: "Form") },
            open: { [weak self] in self?.open($0, from: id) },
            removeBridge: { [weak self] in self?.removeBridge() },
            retireBridges: { [weak self] in self?.registry.retire() }
        ))
        page.title = id
        if id == "Form" { form = page }
        return page
    }
}

@MainActor
final class GuardedBackState: ObservableObject {
    var usesChildBridge = false
    @Published var note = ""
    @Published var mayLeave = false
    @Published var isSaving = false
    @Published var isRead = false
    @Published var hasBridge = true
    @Published var isAsking = false
    @Published var asked = 0
    @Published var outcomes: [String] = []

    /// A changed form asks its question. A running save refuses without one.
    func requestExit() -> Bool {
        asked += 1
        isAsking = !mayLeave && !isSaving && !note.isEmpty
        return mayLeave
    }
}

private struct GuardedBackPage: View {
    @ObservedObject var state: GuardedBackState
    let id: String
    let registry: CobraSystemBackGateRegistry
    let permit: CobraSystemPopPermit
    let goBack: () -> Void
    let open: (String) -> Void
    let removeBridge: () -> Void
    let retireBridges: () -> Void
    private var isForm: Bool { id == "Form" }

    var body: some View {
        VStack(spacing: 16) {
            if isForm {
                TextField("Note", text: $state.note)
                Button(state.mayLeave ? "Refuse Back" : "Allow Back") { state.mayLeave.toggle() }
                Button("Start saving") { state.isSaving = true }
                Button("Open details") { open("Details") }
            }
            if id == "Details" {
                Button("Open notes") { open("Notes") }
                if state.isRead { Text("Marked as read") }
            }
            if isForm || id == "Details" {
                // They change the bridge of the form, also from the screen above it.
                Button("Remove bridge", action: removeBridge)
                // The child bridge has no registry to retire.
                if !state.usesChildBridge { Button("Retire bridge", action: retireBridges) }
            }
            Text("Asked: \(state.asked)")
            Text("Outcomes: \(state.outcomes.joined(separator: ", "))")
        }
        .padding()
        .alert("Discard changes?", isPresented: isForm ? $state.isAsking : .constant(false)) {
            Button("Keep editing", role: .cancel) {}
        }
        .background { if isForm, state.hasBridge { bridge } }
        .toolbar {
            if isForm {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu("More") { Button("Clear note") { state.note = "" } }
                }
            }
            if id == "Details" {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu("More") { Button("Mark as read") { state.isRead = true } }
                }
            }
        }
    }

    @ViewBuilder private var bridge: some View {
        if state.usesChildBridge {
            CobraChildSystemBackBridge(requestOuterPop: state.requestExit, onAuthorisedBack: goBack)
                .allowsHitTesting(false)
        } else {
            CobraSystemBackBridge(
                route: AnyHashable("Form"), registry: registry,
                requestOuterPop: { _ in state.requestExit() },
                systemPopPermit: permit, onAuthorisedBackButtonPop: goBack
            ).allowsHitTesting(false)
        }
    }
}
