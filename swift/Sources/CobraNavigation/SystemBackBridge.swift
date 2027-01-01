import SwiftUI
import UIKit

@MainActor
public struct CobraSystemBackBridge: UIViewControllerRepresentable {
    private let registry: CobraSystemBackGateRegistry
    private let route: AnyHashable
    let requestOuterPop: (String?) -> Bool
    let systemPopPermit: CobraSystemPopPermit
    let onAuthorisedBackButtonPop: () -> Void

    public init(
        route: AnyHashable,
        registry: CobraSystemBackGateRegistry,
        requestOuterPop: @escaping (String?) -> Bool,
        systemPopPermit: CobraSystemPopPermit,
        onAuthorisedBackButtonPop: @escaping () -> Void
    ) {
        self.route = route
        self.registry = registry
        self.requestOuterPop = requestOuterPop
        self.systemPopPermit = systemPopPermit
        self.onAuthorisedBackButtonPop = onAuthorisedBackButtonPop
    }

    public func makeUIViewController(context: Context) -> UIViewController {
        let controller = CobraSystemBackBridgeController(registry: registry)
        controller.configure(
            registry: registry,
            route: route,
            requestOuterPop: requestOuterPop,
            systemPopPermit: systemPopPermit,
            onAuthorisedBackButtonPop: onAuthorisedBackButtonPop
        )
        return controller
    }

    public func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
        guard let controller = uiViewController as? CobraSystemBackBridgeController else { return }
        controller.configure(
            registry: registry,
            route: route,
            requestOuterPop: requestOuterPop,
            systemPopPermit: systemPopPermit,
            onAuthorisedBackButtonPop: onAuthorisedBackButtonPop
        )
    }

    public static func dismantleUIViewController(
        _ uiViewController: UIViewController,
        coordinator: ()
    ) {
        (uiViewController as? CobraSystemBackBridgeController)?.invalidate()
    }
}

@MainActor
final class CobraSystemBackBridgeController: UIViewController {
    private var configurationRevision = 0
    private var registry: CobraSystemBackGateRegistry

    init(registry: CobraSystemBackGateRegistry) {
        self.registry = registry
        super.init(nibName: nil, bundle: nil)
    }

    required init?(coder: NSCoder) { return nil }

    private let bridgeLifetime = UUID()
    private var route: AnyHashable?
    private var requestOuterPop: ((String?) -> Bool)?
    private var systemPopPermit: CobraSystemPopPermit?
    private var onAuthorisedBackButtonPop: (() -> Void)?
    private weak var installedNavigationController: UINavigationController?
    private weak var installedNavigationOwner: UIViewController?
    private var postInstallRefreshQueued = false

    override func loadView() {
        let bridgeView = UIView()
        bridgeView.backgroundColor = .clear
        bridgeView.isUserInteractionEnabled = false
        view = bridgeView
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        installIfCurrent()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        installIfCurrent()
    }

    func configure(
        registry: CobraSystemBackGateRegistry,
        route: AnyHashable,
        requestOuterPop: @escaping (String?) -> Bool,
        systemPopPermit: CobraSystemPopPermit,
        onAuthorisedBackButtonPop: @escaping () -> Void
    ) {
        configurationRevision &+= 1
        let revision = configurationRevision
        if self.registry !== registry {
            let previous = self.registry
            self.registry = registry
            // The page of this bridge if it is on top, or else nil.
            let page = nearestNavigationController().flatMap { currentNavigationOwner(in: $0) }
            previous.retire(replacedBy: registry, startedBy: page)
        }
        guard revision == configurationRevision else { return }
        self.route = route
        self.requestOuterPop = requestOuterPop
        self.systemPopPermit = systemPopPermit
        self.onAuthorisedBackButtonPop = onAuthorisedBackButtonPop
        installIfCurrent()
    }

    private func installIfCurrent(schedulePostInstallRefresh: Bool = true) {
        guard
            let route,
            let requestOuterPop,
            let systemPopPermit,
            let onAuthorisedBackButtonPop,
            let navigationController = nearestNavigationController(),
            let navigationOwner = currentNavigationOwner(in: navigationController)
        else { return }
        registry.gate(for: navigationController)?.configure(
            route: route,
            bridgeLifetime: bridgeLifetime,
            navigationOwner: navigationOwner,
            requestOuterPop: requestOuterPop,
            systemPopPermit: systemPopPermit,
            onAuthorisedBackButtonPop: onAuthorisedBackButtonPop
        )
        installedNavigationController = navigationController
        installedNavigationOwner = navigationOwner
        if schedulePostInstallRefresh {
            schedulePostInstallRefreshIfNeeded()
        }
    }

    private func schedulePostInstallRefreshIfNeeded() {
        guard !postInstallRefreshQueued else { return }
        postInstallRefreshQueued = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.postInstallRefreshQueued = false
            self.installIfCurrent(schedulePostInstallRefresh: false)
        }
    }

    func invalidate() {
        if let route, let navigationController = installedNavigationController,
           let navigationOwner = installedNavigationOwner {
            registry.gate(for: navigationController)?.invalidate(
                route: route,
                bridgeLifetime: bridgeLifetime,
                navigationOwner: navigationOwner
            )
        }
        route = nil
        requestOuterPop = nil
        systemPopPermit = nil
        onAuthorisedBackButtonPop = nil
        installedNavigationController = nil
        installedNavigationOwner = nil
        postInstallRefreshQueued = false
    }

    private func nearestNavigationController() -> UINavigationController? {
        var candidate: UIViewController? = self
        while let current = candidate {
            if let navigationController = current as? UINavigationController {
                return navigationController
            }
            if let navigationController = current.navigationController {
                return navigationController
            }
            candidate = current.parent
        }
        return nil
    }

    private func currentNavigationOwner(in navigationController: UINavigationController) -> UIViewController? {
        guard let owner = navigationController.topViewController else { return nil }
        var candidate: UIViewController? = self
        while let current = candidate {
            if current === owner { return owner }
            candidate = current.parent
        }
        guard
            let bridgeView = viewIfLoaded,
            let ownerView = owner.viewIfLoaded,
            bridgeView.isDescendant(of: ownerView)
        else { return nil }
        return owner
    }
}

@MainActor
/// Own one registry per native host lifetime. A retired registry cannot be reused.
public final class CobraSystemBackGateRegistry {
    private var retired = false
    /// A gate stays after its navigation controller is gone, for as long as a page that it guarded is left.
    private var gates: [CobraSystemBackGate] = []
    private let onRelease: (AnyHashable, String) -> Void
    private let onCancel: (AnyHashable, String) -> Void
    private let isContentBackGesture: (UIGestureRecognizer) -> Bool

    public init(
        onReleaseDeferredResponse: @escaping (AnyHashable, String) -> Void,
        onCancelDeferredResponse: @escaping (AnyHashable, String) -> Void,
        isContentBackGesture: @escaping (UIGestureRecognizer) -> Bool = { _ in false }
    ) {
        onRelease = onReleaseDeferredResponse
        onCancel = onCancelDeferredResponse
        self.isContentBackGesture = isContentBackGesture
    }

    /// Detach only this host's handlers before releasing any deferred caller response.
    public func retire() {
        retire(replacedBy: nil, startedBy: nil)
    }

    /// The replacement keeps Back from UIKit on the pages of the same stack until their own bridges follow. A page
    /// that is in another stack by then, or whose Back action something else has replaced, gets nothing from it.
    /// `startingPage` is the page on top if its own bridge starts the replacement.
    func retire(replacedBy replacement: CobraSystemBackGateRegistry?, startedBy startingPage: UIViewController?) {
        guard !retired else { return }
        retired = true
        let owned = gates
        gates = []
        for gate in owned { gate.retire(replacedBy: replacement, startedBy: startingPage) }
    }

    public func gate(for navigationController: UINavigationController) -> CobraSystemBackGate? {
        retireUnneededGates()
        guard !retired else { return nil }
        if let existing = gates.first(where: { $0.isGate(of: navigationController) }) { return existing }
        let gate = CobraSystemBackGate(
            navigationController: navigationController,
            onReleaseDeferredResponse: onRelease,
            onCancelDeferredResponse: onCancel,
            isContentBackGesture: isContentBackGesture
        )
        gates.append(gate)
        return gate
    }

    private func retireUnneededGates() {
        let unneeded = gates.filter { !$0.isNeeded }
        guard !unneeded.isEmpty else { return }
        // A gate that retires can call the app, which may ask this registry again.
        gates.removeAll { !$0.isNeeded }
        for gate in unneeded { gate.retire() }
    }
}
