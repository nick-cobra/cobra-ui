import SwiftUI
import UIKit

@MainActor
public struct CobraChildSystemBackBridge: UIViewControllerRepresentable {
    private let isContentBackGesture: (UIGestureRecognizer) -> Bool
    let requestOuterPop: () -> Bool
    let onAuthorisedBack: () -> Void

    public init(
        requestOuterPop: @escaping () -> Bool,
        onAuthorisedBack: @escaping () -> Void,
        isContentBackGesture: @escaping (UIGestureRecognizer) -> Bool = { _ in false }
    ) {
        self.requestOuterPop = requestOuterPop
        self.onAuthorisedBack = onAuthorisedBack
        self.isContentBackGesture = isContentBackGesture
    }

    public func makeUIViewController(context: Context) -> UIViewController {
        let controller = CobraChildSystemBackController()
        controller.configure(requestOuterPop: requestOuterPop, onAuthorisedBack: onAuthorisedBack, isContentBackGesture: isContentBackGesture)
        return controller
    }

    public func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
        guard let controller = uiViewController as? CobraChildSystemBackController else { return }
        controller.configure(requestOuterPop: requestOuterPop, onAuthorisedBack: onAuthorisedBack, isContentBackGesture: isContentBackGesture)
    }

    public static func dismantleUIViewController(_ controller: UIViewController, coordinator: ()) {
        (controller as? CobraChildSystemBackController)?.invalidate()
    }
}
@MainActor
private final class CobraChildSystemBackController: UIViewController, UIGestureRecognizerDelegate {
    private var configurationRevision = 0
    private var isContentBackGesture: (UIGestureRecognizer) -> Bool = { _ in false }
    private var requestOuterPop: (() -> Bool)?
    private var onAuthorisedBack: (() -> Void)?
    private weak var installedNavigationController: UINavigationController?
    private weak var installedOwner: UIViewController?
    private var installedBackAction: UIAction?
    private let historyList = CobraBackHistoryList()
    private var discoveredRevision: Int?
    private var edgeGate: UIScreenEdgePanGestureRecognizer?
    private var contentGate: CobraChildContentPopGate?
    private var postInstallRefreshQueued = false
    private var retired = false

    override func loadView() {
        view = UIView()
        view.backgroundColor = .clear
        view.isUserInteractionEnabled = false
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        installIfCurrent(forceDiscovery: true)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        installIfCurrent()
    }

    func configure(
        requestOuterPop: @escaping () -> Bool,
        onAuthorisedBack: @escaping () -> Void,
        isContentBackGesture: @escaping (UIGestureRecognizer) -> Bool
    ) {
        guard !retired else { return }
        configurationRevision &+= 1
        self.isContentBackGesture = isContentBackGesture
        self.requestOuterPop = requestOuterPop
        self.onAuthorisedBack = onAuthorisedBack
        installIfCurrent()
    }

    private func installIfCurrent(forceDiscovery: Bool = false) {
        guard !retired else { return }
        var candidate: UIViewController? = self
        var navigation: UINavigationController?
        while let controller = candidate {
            if let found = controller.navigationController { navigation = found; break }
            candidate = controller.parent
        }
        guard let navigation, let owner = navigation.topViewController else { return }
        candidate = self
        var ownsTop = false
        while let controller = candidate {
            if controller === owner { ownsTop = true; break }
            candidate = controller.parent
        }
        guard ownsTop else { return }
        if installedOwner === owner, let installedBackAction,
           let currentAction = owner.navigationItem.backAction,
           currentAction !== installedBackAction {
            // A newer installation has taken ownership. SwiftUI can still update
            // this controller immediately before dismantling it; do not reclaim it.
            invalidate()
            return
        }
        let freshOwner = installedOwner !== owner
        if freshOwner {
            invalidateGestures()
            installedOwner = owner
            installedNavigationController = navigation
            historyList.keepOff(in: navigation.navigationBar) { [weak self] in
                guard let self, let owner = self.installedOwner else { return false }
                // On a page above this one, UIKit's list would remove this one without asking.
                return self.installedNavigationController?.viewControllers.contains { $0 === owner } == true
            }
            if #available(iOS 26.0, *) {
                let content = CobraChildContentPopGate(
                    prepare: { [weak self] in
                        self?.installIfCurrent(forceDiscovery: true)
                    },
                    allowsPop: { [weak self] in self?.permitsCurrentExit() == true }
                )
                content.delegate = self
                content.cancelsTouchesInView = false
                navigation.view.addGestureRecognizer(content)
                contentGate = content
            } else {
                let edge = UIScreenEdgePanGestureRecognizer(target: self, action: #selector(vetoGesture(_:)))
                edge.edges = .left
                edge.delegate = self
                edge.cancelsTouchesInView = false
                navigation.view.addGestureRecognizer(edge)
                edgeGate = edge
            }
        }
        let gate: UIGestureRecognizer? = contentGate ?? edgeGate
        if let gate {
            navigation.interactivePopGestureRecognizer?.require(toFail: gate)
            if #available(iOS 26.0, *) {
                navigation.interactiveContentPopGestureRecognizer?.require(toFail: gate)
            }
        }
        if #available(iOS 16.0, *) {
            // Writing backAction invalidates the navigation bar, whose layout pass
            // re-enters here from viewDidLayoutSubviews: write only an action that
            // actually changed, or that feedback rewrites the action on every pass
            // and saturates the main thread (#7682). Both sides start nil on a fresh
            // owner, so the nil installedBackAction case must still write.
            if owner === navigation.viewControllers.first {
                // UIKit would draw a Back button for the action, with no page to go back to.
                CobraBackEscape.removeAction(from: owner)
                installedBackAction = nil
            } else if installedBackAction == nil || owner.navigationItem.backAction !== installedBackAction {
                owner.navigationItem.backAction = UIAction { [weak self, weak owner] _ in
                    guard let self, let owner, self.installedOwner === owner,
                          self.installedNavigationController?.topViewController === owner,
                          self.permitsCurrentExit() else { return }
                    self.onAuthorisedBack?()
                }
                installedBackAction = owner.navigationItem.backAction
            }
            if let installedBackAction { CobraBackEscape.run(installedBackAction, for: navigation.navigationBar) }
        }
        // Discovery is event-driven for the same reason: a pass that only follows the
        // bridge's own bar invalidation must not re-walk the hierarchy. The forced
        // queued refresh below is reserved for installation and ownership changes,
        // where the adopting pass may have discovered nothing yet. A recogniser
        // added outside these windows is classified by the next appearance,
        // configuration or content-gate prepare pass.
        if forceDiscovery || freshOwner || discoveredRevision != configurationRevision {
            discoveredRevision = configurationRevision
            if contentGate != nil {
                prioritiseSystemEdgePop(navigation.interactivePopGestureRecognizer, overContentPansIn: owner.viewIfLoaded)
            }
            // Embedded content back recognisers must wait for the system preflight.
            var hierarchyRoot = navigation.view!
            while let parent = hierarchyRoot.superview, !(parent is UIWindow) { hierarchyRoot = parent }
            var pendingViews = [hierarchyRoot]
            while let childView = pendingViews.popLast() {
                pendingViews.append(contentsOf: childView.subviews)
                for recogniser in childView.gestureRecognizers ?? [] {
                    if isContentBackGesture(recogniser), let gate {
                        recogniser.require(toFail: gate)
                    }
                }
            }
        }
        if freshOwner && !postInstallRefreshQueued {
            postInstallRefreshQueued = true
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                self.postInstallRefreshQueued = false
                self.installIfCurrent(forceDiscovery: true)
            }
        }
    }

    private func permitsCurrentExit() -> Bool {
        guard !retired, let owner = installedOwner, let navigation = installedNavigationController,
              navigation.topViewController === owner else { return false }
        // The first page has nothing to go back to, so a swipe there asks nobody.
        guard owner !== navigation.viewControllers.first else { return true }
        let revision = configurationRevision
        let allowed = requestOuterPop?() == true
        return allowed && revision == configurationRevision && installedOwner === owner &&
            installedNavigationController === navigation && navigation.topViewController === owner
    }

    func gestureRecognizerShouldBegin(_ recogniser: UIGestureRecognizer) -> Bool {
        guard !retired, let owner = installedOwner, installedNavigationController?.topViewController === owner else { return false }
        if recogniser === contentGate { return true }
        return !permitsCurrentExit()
    }

    func gestureRecognizer(_ recogniser: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        guard recogniser === contentGate else { return false }
        if #available(iOS 26.0, *), other === installedNavigationController?.interactiveContentPopGestureRecognizer { return false }
        return other !== installedNavigationController?.interactivePopGestureRecognizer
    }

    @objc private func vetoGesture(_ recogniser: UIGestureRecognizer) {}

    private func invalidateGestures() {
        if let edgeGate { edgeGate.view?.removeGestureRecognizer(edgeGate) }
        if let contentGate { contentGate.view?.removeGestureRecognizer(contentGate) }
        edgeGate = nil
        contentGate = nil
    }

    func invalidate() {
        guard !retired else { return }
        retired = true
        configurationRevision &+= 1
        invalidateGestures()
        historyList.stop()
        if #available(iOS 16.0, *), let owner = installedOwner,
           let action = installedBackAction, owner.navigationItem.backAction === action {
            owner.navigationItem.backAction = nil
        }
        installedBackAction = nil
        installedOwner = nil
        installedNavigationController = nil
        requestOuterPop = nil
        onAuthorisedBack = nil
    }
}

/// Stay possible until directional intent is known, so UIKit cannot prevent the preflight gate.
/// Clean gestures fail here and continue through the stock interactive transition.
@MainActor
final class CobraChildContentPopGate: UIGestureRecognizer {
    let prepare: () -> Void
    private let allowsPop: () -> Bool
    private var start: CGPoint?
    private var belongsToList = false

    init(prepare: @escaping () -> Void, allowsPop: @escaping () -> Bool) {
        self.prepare = prepare
        self.allowsPop = allowsPop
        super.init(target: nil, action: nil)
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesBegan(touches, with: event)
        prepare()
        guard state == .possible, start == nil, touches.count == 1, let touch = touches.first else {
            state = .failed
            return
        }
        let location = touch.location(in: view)
        start = location
        if let view {
            belongsToList = CobraBackGestureIntent.belongsToList(at: location, touching: touch.view, in: view)
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesMoved(touches, with: event)
        guard state == .possible, let start, let touch = touches.first else { return }
        let location = touch.location(in: view)
        let horizontal = location.x - start.x
        let vertical = location.y - start.y
        guard max(abs(horizontal), abs(vertical)) >= 8 else { return }
        let leading = view?.effectiveUserInterfaceLayoutDirection == .rightToLeft ? horizontal < 0 : horizontal > 0
        guard abs(horizontal) > abs(vertical), leading else {
            state = .failed
            return
        }
        if belongsToList {
            // Nobody is asked. Begin all the same: a failed gate would release the system's own pops.
            state = .began
            return
        }
        cancelsTouchesInView = !allowsPop()
        state = cancelsTouchesInView ? .began : .failed
    }

    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesEnded(touches, with: event)
        if state == .began || state == .changed { state = .ended }
        else if state == .possible { state = .failed }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesCancelled(touches, with: event)
        if state == .began || state == .changed { state = .cancelled }
        else if state == .possible { state = .failed }
    }

    override func reset() {
        super.reset()
        start = nil
        belongsToList = false
        cancelsTouchesInView = false
    }
}
