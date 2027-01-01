import CobraNavigation
import SwiftUI
import UIKit

/// List > Detail > Child on one native stack. The pages have UIKit's own Back button, or bridges with one registry. The guard of Detail refuses.
@MainActor
final class QuickBackScene {
    static let launchArgument = "--quick-back"
    static let bridgeArgument = "--with-bridges"

    private static let pages = ["List", "Detail", "Child"]
    private let state = QuickBackState()
    private let permit = CobraSystemPopPermit()
    private let identity = CobraNavigationHostIdentity(context: "quick-back", mount: UUID().uuidString)
    private lazy var host = CobraNavigationHost(
        identity: identity, navigationController: controller,
        rootEntry: CobraNavigationEntry(id: "List", destination: "List", parentID: nil),
        makeController: { [weak self] in self?.makePage($0.id) },
        onOutcome: { [weak self] in self?.record($0) }
    )
    private(set) lazy var controller = makeCobraNavigationController(root: makePage("List"))

    init() { _ = host }

    func retire() {
        state.registry.retire()
        host.retire()
    }

    private func execute(_ operation: CobraNavigationOperation, id: String, from source: String) {
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: source), operationID: id
            ), operation: operation
        ))
    }

    /// Shows what happened to each entry that Back left.
    private func record(_ outcome: CobraNavigationOutcome) {
        switch outcome {
        case .accepted(let request) where request.operationID != "open":
            state.outcomes.append("accepted \(request.source.entryID)")
        case .committed(let request, let visible) where request.operationID != "open":
            state.outcomes.append("committed \(request.source.entryID) at \(visible.entryID)")
        case .cancelled(let request): state.outcomes.append("cancelled \(request.source.entryID)")
        case .rejected(let request): state.outcomes.append("rejected \(request.source.entryID)")
        default: break
        }
    }

    private func makePage(_ id: String) -> UIViewController {
        let index = Self.pages.firstIndex(of: id)!
        let next = index + 1 < Self.pages.count ? Self.pages[index + 1] : nil
        let page = UIHostingController(rootView: QuickBackPage(
            state: state, id: id, next: next, permit: permit,
            open: { [weak self] in
                guard let next else { return }
                self?.execute(.push(CobraNavigationEntry(id: next, destination: next, parentID: id)), id: "open", from: id)
            },
            goBack: { [weak self] in
                self?.execute(.pop(parentID: Self.pages[index - 1]), id: UUID().uuidString, from: id)
            }
        ))
        page.title = id
        return page
    }
}

@MainActor
private final class QuickBackState: ObservableObject {
    let hasBridges = ProcessInfo.processInfo.arguments.contains(QuickBackScene.bridgeArgument)
    @Published private(set) var registry = makeRegistry()
    private(set) var generation = 1
    /// The generation of the registry behind each question, in order.
    @Published private(set) var questions: [Int] = []
    @Published var outcomes: [String] = []

    func replaceRegistry() {
        generation += 1
        registry = Self.makeRegistry()
    }

    func recordQuestion(registry generation: Int) { questions.append(generation) }

    private static func makeRegistry() -> CobraSystemBackGateRegistry {
        CobraSystemBackGateRegistry(onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in })
    }
}

private struct QuickBackPage: View {
    @ObservedObject var state: QuickBackState
    let id: String
    let next: String?
    let permit: CobraSystemPopPermit
    let open: () -> Void
    let goBack: () -> Void

    var body: some View {
        let generation = state.generation
        VStack(spacing: 16) {
            if let next { Button("Open \(next)", action: open) }
            Button("Retire bridges") { state.registry.retire() }
            Button("Replace registry", action: state.replaceRegistry)
            Text("Asked: \(state.questions.count)")
            Text("Registries that asked: \(state.questions.isEmpty ? "none" : state.questions.map(String.init).joined(separator: ", "))")
            Text("Outcomes: \(state.outcomes.joined(separator: ", "))")
        }
        .frame(maxWidth: .infinity)
        .padding()
        .background {
            if state.hasBridges, id != "List" {
                CobraSystemBackBridge(
                    route: AnyHashable(id), registry: state.registry,
                    requestOuterPop: { _ in state.recordQuestion(registry: generation); return id != "Detail" },
                    systemPopPermit: permit, onAuthorisedBackButtonPop: goBack
                ).allowsHitTesting(false)
            }
        }
    }
}
