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
private final class CobraSystemBackBridgeController: UIViewController {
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
            previous.retire(replacedBy: registry)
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
    private let gates = NSMapTable<UINavigationController, CobraSystemBackGate>.weakToStrongObjects()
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
        retire(replacedBy: nil)
    }

    /// The replacement keeps the Back buttons of the other pages from UIKit until their bridges follow.
    func retire(replacedBy replacement: CobraSystemBackGateRegistry?) {
        guard !retired else { return }
        retired = true
        let owned = gates.objectEnumerator()?.allObjects as? [CobraSystemBackGate] ?? []
        gates.removeAllObjects()
        for gate in owned { gate.retire(replacedBy: replacement) }
    }

    public func gate(for navigationController: UINavigationController) -> CobraSystemBackGate? {
        guard !retired else { return nil }
        if let existing = gates.object(forKey: navigationController) { return existing }
        let gate = CobraSystemBackGate(
            navigationController: navigationController,
            onReleaseDeferredResponse: onRelease,
            onCancelDeferredResponse: onCancel,
            isContentBackGesture: isContentBackGesture
        )
        gates.setObject(gate, forKey: navigationController)
        return gate
    }
}
