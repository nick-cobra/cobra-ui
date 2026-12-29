import CobraNavigation
import SwiftUI
import UIKit

/// Start > Page on one native stack. Launch arguments choose the Back bridge of the page, its guard and its content.
@MainActor
final class GuardedSwipeScene {
    static let launchArgument = "--guarded-swipe"

    let state = GuardedSwipeState()
    private let permit = CobraSystemPopPermit()
    private let identity = CobraNavigationHostIdentity(context: "guarded-swipe", mount: UUID().uuidString)
    private lazy var registry = CobraSystemBackGateRegistry(
        onReleaseDeferredResponse: { [weak self] _, _ in self?.state.releases += 1 },
        onCancelDeferredResponse: { _, _ in }
    )
    private lazy var host = CobraNavigationHost(
        identity: identity, navigationController: controller,
        rootEntry: CobraNavigationEntry(id: "Start", destination: "Start", parentID: nil),
        makeController: { [weak self] in self?.makePage($0.id) },
        onOutcome: { [weak self] in
            guard case .committed(_, let visible) = $0, visible.entryID == "Start" else { return }
            self?.state.exits += 1
        }
    )
    private(set) lazy var controller = makeCobraNavigationController(root: makePage("Start"))

    init() {
        execute(.push(CobraNavigationEntry(id: "Page", destination: "Page", parentID: "Start")), from: "Start")
    }

    func retire() {
        registry.retire()
        host.retire()
    }

    private func execute(_ operation: CobraNavigationOperation, from source: String) {
        host.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(
                source: CobraNavigationEntryAddress(host: identity, entryID: source), operationID: UUID().uuidString
            ), operation: operation
        ), animated: false)
    }

    /// Counts a tap only after two frames in which no Back gesture and no page change was under way.
    /// Whatever a drag has queued, such as a release or an exit, is counted by then.
    func countTapOnceQuiet(isMoving: (() -> Bool)? = nil) {
        QuietFrames(isMoving: isMoving ?? { [weak self] in self?.isMoving == true }) { [weak self] in
            self?.state.taps += 1
        }.wait()
    }

    /// The navigation view holds UIKit's Back gestures and the gates of the bridges.
    private var isMoving: Bool {
        controller.transitionCoordinator != nil
            || controller.view.gestureRecognizers?.contains { $0.state != .possible } == true
    }

    private func makePage(_ id: String) -> UIViewController {
        let page = UIHostingController(rootView: GuardedSwipePage(
            state: state, isGuarded: id == "Page", registry: registry, permit: permit,
            goBack: { [weak self] in self?.execute(.pop(parentID: "Start"), from: "Page") },
            tap: { [weak self] in self?.countTapOnceQuiet() }
        ))
        page.title = id
        return page
    }
}

/// Looks once in each frame of the display and is done after two quiet ones in a row. The display link keeps it until then.
@MainActor
private final class QuietFrames: NSObject {
    private let isMoving: () -> Bool
    private let done: () -> Void
    private var quiet = 0

    init(isMoving: @escaping () -> Bool, done: @escaping () -> Void) {
        self.isMoving = isMoving
        self.done = done
    }

    func wait() { CADisplayLink(target: self, selector: #selector(frame(_:))).add(to: .main, forMode: .common) }

    @objc private func frame(_ link: CADisplayLink) {
        quiet = isMoving() ? 0 : quiet + 1
        guard quiet == 2 else { return }
        link.invalidate()
        done()
    }
}

@MainActor
final class GuardedSwipeState: ObservableObject {
    let bridge = UserDefaults.standard.string(forKey: "bridge")
    let content = UserDefaults.standard.string(forKey: "content")
    private let policy = UserDefaults.standard.string(forKey: "guard")
    /// Apart from the rest, so that scrolling does not configure the bridge again.
    let offset = GuardedSwipeOffset()
    @Published var requests = 0
    @Published var releases = 0
    @Published var exits = 0
    @Published var panelIsOpen = true
    @Published var taps = 0

    func requestExit() -> Bool {
        requests += 1
        if policy == "panel", panelIsOpen {
            panelIsOpen = false
            return false
        }
        return policy != "refuse"
    }
}

@MainActor
final class GuardedSwipeOffset: ObservableObject {
    @Published var value = 0
}

private struct GuardedSwipePage: View {
    @ObservedObject var state: GuardedSwipeState
    let isGuarded: Bool
    let registry: CobraSystemBackGateRegistry
    let permit: CobraSystemPopPermit
    let goBack: () -> Void
    let tap: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Text("Requests \(state.requests), releases \(state.releases), exits \(state.exits), panel \(state.panelIsOpen ? "open" : "closed")")
            Button("Taps: \(state.taps)") { tap() }
            if isGuarded {
                GuardedSwipeOffsetText(offset: state.offset)
                GuardedSwipeContent(kind: state.content, offset: state.offset).frame(height: 240)
            }
        }
        .frame(maxWidth: .infinity)
        .background { if isGuarded { bridge } }
    }

    @ViewBuilder private var bridge: some View {
        if state.bridge == "child" {
            CobraChildSystemBackBridge(requestOuterPop: state.requestExit, onAuthorisedBack: goBack)
                .allowsHitTesting(false)
        } else if state.bridge == "system" {
            CobraSystemBackBridge(
                route: AnyHashable("Page"), registry: registry,
                requestOuterPop: { _ in state.requestExit() },
                systemPopPermit: permit, onAuthorisedBackButtonPop: goBack
            ).allowsHitTesting(false)
        }
    }
}

private struct GuardedSwipeOffsetText: View {
    @ObservedObject var offset: GuardedSwipeOffset
    var body: some View { Text("Offset: \(offset.value)") }
}

/// A row that is scrolled to its middle or stands at its start, a column, or a view that does not scroll.
private struct GuardedSwipeContent: UIViewRepresentable {
    let kind: String?
    let offset: GuardedSwipeOffset

    func makeCoordinator() -> Coordinator { Coordinator(offset) }

    func makeUIView(context: Context) -> UIView {
        let isColumn = kind == "column"
        let view = kind == "plain" ? UIView() : UIScrollView()
        view.accessibilityIdentifier = "Content"
        view.backgroundColor = .systemGray5
        guard let list = view as? UIScrollView else {
            view.isAccessibilityElement = true
            return view
        }
        for index in 0..<12 {
            let tile = UIView(frame: isColumn ? CGRect(x: 0, y: index * 100, width: 1200, height: 90)
                                              : CGRect(x: index * 100, y: 0, width: 90, height: 240))
            tile.backgroundColor = .systemTeal
            list.addSubview(tile)
        }
        list.contentSize = isColumn ? CGSize(width: 1, height: 1200) : CGSize(width: 1200, height: 240)
        list.delegate = context.coordinator
        if kind == "scrolled-row" { list.contentOffset.x = 600 }
        return list
    }

    func updateUIView(_ view: UIView, context: Context) {}

    final class Coordinator: NSObject, UIScrollViewDelegate {
        private let offset: GuardedSwipeOffset
        init(_ offset: GuardedSwipeOffset) { self.offset = offset }

        func scrollViewDidScroll(_ list: UIScrollView) {
            let value = Int(list.contentOffset.x)
            DispatchQueue.main.async { [offset] in offset.value = value }
        }
    }
}
