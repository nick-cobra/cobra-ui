import UIKit

@MainActor
public final class CobraSystemPopPermit {
    public init() {}

    private var route: AnyHashable?
    private var vetoedRoute: AnyHashable?
    private var nextToken = 0
    private var token = 0
    private var onConsume: ((AnyHashable, Int) -> Void)?

    public func issue(
        for route: AnyHashable,
        onConsume: @escaping (AnyHashable, Int) -> Void
    ) -> Int {
        nextToken &+= 1
        token = nextToken
        self.route = route
        vetoedRoute = nil
        self.onConsume = onConsume
        return token
    }

    public func consume(for route: AnyHashable) -> Bool {
        guard self.route == route else { return false }
        let token = token
        let onConsume = self.onConsume
        self.route = nil
        self.onConsume = nil
        onConsume?(route, token)
        return true
    }

    public func revoke(route: AnyHashable, token: Int) {
        guard self.route == route, self.token == token else { return }
        self.route = nil
        onConsume = nil
    }

    public func issueVeto(for route: AnyHashable) {
        vetoedRoute = route
    }

    public func clearVeto(for route: AnyHashable) {
        guard vetoedRoute == route else { return }
        vetoedRoute = nil
    }

    public func consumeVeto(for route: AnyHashable) -> Bool {
        guard vetoedRoute == route else { return false }
        vetoedRoute = nil
        return true
    }
}

@MainActor
private struct CobraSystemPopPreflight {
    let allowsSystemPop: Bool
    let route: AnyHashable?

    static let allow = CobraSystemPopPreflight(allowsSystemPop: true, route: nil)
}

enum CobraBackGestureIntent {
    static func completes(translation: CGFloat, velocity: CGFloat, width: CGFloat, rightToLeft: Bool) -> Bool {
        guard width > 0 else { return false }
        let direction: CGFloat = rightToLeft ? -1 : 1
        // The protected system transition cannot start; estimate its settled travel
        // using UIKit's normal deceleration, including the direction of a flick.
        let rate = UIScrollView.DecelerationRate.normal.rawValue
        let projection = velocity * rate / (1000 * (1 - rate))
        return direction * (translation + projection) > width / 2
    }

    /// UIKit does not publish the width of its edge area, so this is the library's own choice.
    private static let edgeWidth: CGFloat = 24

    /// A drag away from the edge belongs to a list under the finger that can still scroll in the Back direction.
    @MainActor
    static func belongsToList(at location: CGPoint, touching touchedView: UIView?, in container: UIView) -> Bool {
        let rightToLeft = container.effectiveUserInterfaceLayoutDirection == .rightToLeft
        guard (rightToLeft ? container.bounds.maxX - location.x : location.x - container.bounds.minX) > edgeWidth
        else { return false }
        var candidate = touchedView
        while let view = candidate, view !== container {
            if let list = view as? UIScrollView, list.isScrollEnabled, list.panGestureRecognizer.isEnabled {
                let inset = list.adjustedContentInset
                // A bounce moves a list away from its start even when it has nothing to scroll sideways.
                let canScrollSideways = list.contentSize.width + inset.left + inset.right - list.bounds.width > 0.5
                let remaining = rightToLeft
                    ? list.contentSize.width + inset.right - list.bounds.width - list.contentOffset.x
                    : list.contentOffset.x + inset.left
                if canScrollSideways, remaining > 0.5 { return true }
            }
            candidate = view.superview
        }
        return false
    }
}

/// Pans in the page otherwise take an edge swipe while a content gate waits for its direction.
@MainActor
func prioritiseSystemEdgePop(_ systemEdgePop: UIGestureRecognizer?, overContentPansIn ownerView: UIView?) {
    guard let systemEdgePop, let ownerView else { return }
    var pendingViews = [ownerView]
    while let view = pendingViews.popLast() {
        pendingViews.append(contentsOf: view.subviews)
        for recogniser in view.gestureRecognizers ?? [] where recogniser is UIPanGestureRecognizer {
            recogniser.require(toFail: systemEdgePop)
        }
    }
}

struct CobraBackGestureMotion {
    private static let momentumWindow: TimeInterval = 0.1
    private var samples: [(x: CGFloat, time: TimeInterval)] = []

    mutating func record(x: CGFloat, at time: TimeInterval) {
        if let last = samples.last, time <= last.time { return }
        samples.removeAll { time - $0.time > Self.momentumWindow }
        if let first = samples.first, let last = samples.last {
            if x == last.x {
                samples.removeAll(keepingCapacity: true)
            } else if (x - last.x) * (last.x - first.x) < 0 {
                samples = [last]
            }
        }
        samples.append((x, time))
    }

    func velocity(at releaseTime: TimeInterval) -> CGFloat {
        guard let first = samples.first, let last = samples.last, last.time > first.time,
              releaseTime - last.time <= Self.momentumWindow else { return 0 }
        // A fast flick can end partway through a frame. Use the recent movement in the release direction.
        return (last.x - first.x) / (last.time - first.time)
    }
}

@MainActor
public final class CobraDeferredExitResponse {
    public typealias Scheduler = (@escaping () -> Void) -> Void

    private let schedule: Scheduler
    private let onRelease: (AnyHashable, String) -> Void
    private let onCancel: (AnyHashable, String) -> Void
    private var response: (route: AnyHashable, token: String)?
    private var releaseScheduled = false

    public init(
        schedule: @escaping Scheduler = { callback in
            DispatchQueue.main.async(execute: callback)
        },
        onRelease: @escaping (AnyHashable, String) -> Void,
        onCancel: @escaping (AnyHashable, String) -> Void
    ) {
        self.schedule = schedule
        self.onRelease = onRelease
        self.onCancel = onCancel
    }

    public func deferResponse(route: AnyHashable, token: String) {
        let previous = response
        if let previous {
            guard previous.route != route || previous.token != token else { return }
        }
        response = (route, token)
        releaseScheduled = false
        // Establish the replacement before callbacks can reserve an even newer response.
        if let previous { onCancel(previous.route, previous.token) }
    }

    public func releaseWhenGestureSettles() {
        guard let response, !releaseScheduled else { return }
        releaseScheduled = true
        schedule { [weak self] in
            guard
                let self,
                let pendingResponse = self.response,
                pendingResponse.route == response.route,
                pendingResponse.token == response.token
            else { return }
            self.response = nil
            self.releaseScheduled = false
            self.onRelease(pendingResponse.route, pendingResponse.token)
        }
    }

    public func cancel() {
        guard let response else { return }
        self.response = nil
        releaseScheduled = false
        onCancel(response.route, response.token)
    }
}

@MainActor
public final class CobraSystemBackGate: NSObject, UIGestureRecognizerDelegate {
    private let onReleaseDeferredResponse: (AnyHashable, String) -> Void
    private let onCancelDeferredResponse: (AnyHashable, String) -> Void
    private let isContentBackGesture: (UIGestureRecognizer) -> Bool

    private weak var navigationController: UINavigationController?
    private weak var navigationOwner: UIViewController?
    private var route: AnyHashable?
    private var bridgeLifetime: UUID?
    private var requestOuterPop: ((String?) -> Bool)?
    private var systemPopPermit: CobraSystemPopPermit?
    private var onAuthorisedBackButtonPop: (() -> Void)?
    /// The action this gate installed on each page. A page below keeps its own while another one is on top.
    /// Two pages of an app may compare equal, so a page is found by identity.
    private let installedBackActions = NSMapTable<UIViewController, UIAction>(
        keyOptions: [.weakMemory, .objectPointerPersonality], valueOptions: .strongMemory
    )
    private let historyList = CobraBackHistoryList()
    private var leadingEdgeGate: UIScreenEdgePanGestureRecognizer?
    private var contentGate: CobraSystemContentPopGate?
    private weak var edgeSystemPopGesture: UIGestureRecognizer?
    private weak var contentSystemPopGesture: UIGestureRecognizer?
    private var pendingGestureRoute: AnyHashable?
    private var leadingEdgeDeferredResponse: CobraDeferredExitResponse?
    private var activeSystemPopGestureID: ObjectIdentifier?
    private var activePermit: (
        route: AnyHashable,
        token: Int,
        permit: CobraSystemPopPermit
    )?
    private var retired = false
    private var invalidationRequested = false
    private var invalidationBridgeLifetime: UUID?

    public init(
        navigationController: UINavigationController,
        onReleaseDeferredResponse: @escaping (AnyHashable, String) -> Void,
        onCancelDeferredResponse: @escaping (AnyHashable, String) -> Void,
        isContentBackGesture: @escaping (UIGestureRecognizer) -> Bool = { _ in false }
    ) {
        self.navigationController = navigationController
        self.onReleaseDeferredResponse = onReleaseDeferredResponse
        self.onCancelDeferredResponse = onCancelDeferredResponse
        self.isContentBackGesture = isContentBackGesture
        super.init()
        installGesturesIfNeeded()
    }

    func isGate(of navigationController: UINavigationController) -> Bool {
        self.navigationController === navigationController
    }

    /// Without its navigation controller, a gate only has to take its action from the pages that are left.
    var isNeeded: Bool {
        navigationController != nil || installedBackActions.keyEnumerator().nextObject() != nil
    }

    public func configure(
        route: AnyHashable,
        bridgeLifetime: UUID,
        navigationOwner: UIViewController,
        requestOuterPop: @escaping (String?) -> Bool,
        systemPopPermit: CobraSystemPopPermit,
        onAuthorisedBackButtonPop: @escaping () -> Void
    ) {
        guard !retired else { return }
        if invalidationBridgeLifetime != bridgeLifetime {
            invalidationRequested = false
            invalidationBridgeLifetime = nil
        }
        self.route = route
        self.bridgeLifetime = bridgeLifetime
        self.navigationOwner = navigationOwner
        self.requestOuterPop = requestOuterPop
        self.systemPopPermit = systemPopPermit
        self.onAuthorisedBackButtonPop = onAuthorisedBackButtonPop
        installGesturesIfNeeded()
        guardBack(on: navigationOwner)
    }

    /// Back and VoiceOver's escape gesture both run this gate's action while the page is on top.
    private func guardBack(on page: UIViewController) {
        guard !retired else { return }
        installBackAction(on: page)
        if let bar = navigationController?.navigationBar, let action = installedBackActions.object(forKey: page) {
            CobraBackEscape.run(action, for: bar)
        }
    }

    public func invalidate(route: AnyHashable, bridgeLifetime: UUID, navigationOwner: UIViewController) {
        guard
            self.route == route,
            self.bridgeLifetime == bridgeLifetime,
            self.navigationOwner === navigationOwner
        else { return }
        invalidationRequested = true
        invalidationBridgeLifetime = bridgeLifetime
        pendingGestureRoute = nil
        leadingEdgeDeferredResponse?.cancel()
        contentGate?.cancelDeferredResponse()
        finishInvalidationIfPossible()
    }

    /// Permanently retire a host scope, including an in-flight interactive permit.
    public func retire() {
        retire(replacedBy: nil, startedBy: nil)
    }

    /// Pages get an action of the replacement, which does nothing until their own bridge configures it.
    /// A configured page on top gets none when its own bridge starts this, as that bridge installs the next action at once.
    /// A page that is in another stack now gets none either: the replacement may never have a bridge there.
    func retire(replacedBy replacement: CobraSystemBackGateRegistry?, startedBy startingPage: UIViewController?) {
        guard !retired else { return }
        retired = true
        let successor = navigationController.flatMap { replacement?.gate(for: $0) }
        let configuredPage = navigationOwner
        revokeActivePermit()
        if let route { systemPopPermit?.clearVeto(for: route) }
        route = nil
        bridgeLifetime = nil
        navigationOwner = nil
        requestOuterPop = nil
        systemPopPermit = nil
        onAuthorisedBackButtonPop = nil
        pendingGestureRoute = nil
        activeSystemPopGestureID = nil
        invalidationRequested = false
        invalidationBridgeLifetime = nil
        historyList.stop()
        for page in installedBackActions.keyEnumerator().allObjects.compactMap({ $0 as? UIViewController }) {
            let isInAnotherStack = page.navigationController.map { $0 !== navigationController } ?? false
            let bindsItsOwnNextAction = page === startingPage && page === configuredPage
                && page === navigationController?.topViewController
            if removeBackAction(from: page), !isInAnotherStack, !bindsItsOwnNextAction { successor?.guardBack(on: page) }
        }
        for recogniser in uniqueGestures([edgeSystemPopGesture, contentSystemPopGesture]) {
            recogniser.removeTarget(self, action: #selector(systemPopGestureDidChange(_:)))
        }
        edgeSystemPopGesture = nil
        contentSystemPopGesture = nil
        let leadingResponse = leadingEdgeDeferredResponse
        let content = contentGate
        leadingEdgeDeferredResponse = nil
        if let leading = leadingEdgeGate { leading.view?.removeGestureRecognizer(leading) }
        if let content { content.view?.removeGestureRecognizer(content) }
        leadingEdgeGate = nil
        contentGate = nil
        // Clear authority before callbacks, which may re-enter host configuration.
        leadingResponse?.cancel()
        content?.cancelDeferredResponse()
    }

    private func installGesturesIfNeeded() {
        guard let navigationController, let navigationView = navigationController.viewIfLoaded else {
            return
        }
        let gate: UIGestureRecognizer
        if #available(iOS 26.0, *) {
            if contentGate == nil {
                let contentGate = CobraSystemContentPopGate(
                    preflightSystemGesture: { [weak self] token in
                        self?.preflightSystemGesture(presentationDeferralToken: token) ?? .allow
                    },
                    prepareForGesture: { [weak self] in
                        guard
                            let self,
                            let navigationController = self.navigationController,
                            let navigationOwner = self.navigationOwner,
                            let contentGate = self.contentGate,
                            self.isCurrent(navigationOwner)
                        else { return }
                        self.bindGestureDependencies(
                            in: navigationController,
                            owner: navigationOwner,
                            requiring: contentGate
                        )
                    },
                    releaseDeferredResponse: { [weak self] route, token in
                        self?.releaseDeferredResponse(route: route, token: token)
                    },
                    cancelDeferredResponse: { [weak self] route, token in
                        self?.cancelDeferredResponse(route: route, token: token)
                    }
                )
                contentGate.delegate = self
                navigationView.addGestureRecognizer(contentGate)
                self.contentGate = contentGate
            }
            guard let contentGate else { return }
            gate = contentGate
        } else {
            if leadingEdgeGate == nil {
                let leadingEdgeGate = UIScreenEdgePanGestureRecognizer(
                    target: self,
                    action: #selector(gateDidChange(_:))
                )
                leadingEdgeGate.delegate = self
                leadingEdgeGate.cancelsTouchesInView = false
                leadingEdgeGate.edges = navigationView.effectiveUserInterfaceLayoutDirection == .rightToLeft
                    ? .right : .left
                navigationView.addGestureRecognizer(leadingEdgeGate)
                self.leadingEdgeGate = leadingEdgeGate
            }
            guard let leadingEdgeGate else { return }
            gate = leadingEdgeGate
        }
        bindGestureDependencies(in: navigationController, owner: navigationOwner, requiring: gate)
        DispatchQueue.main.async { [weak self, weak navigationController, weak navigationOwner] in
            guard
                let self,
                let navigationController,
                let navigationOwner,
                self.isCurrent(navigationOwner),
                let gate = self.contentGate ?? self.leadingEdgeGate
            else { return }
            self.bindGestureDependencies(in: navigationController, owner: navigationOwner, requiring: gate)
        }
    }

    private func bindGestureDependencies(
        in navigationController: UINavigationController,
        owner: UIViewController?,
        requiring gate: UIGestureRecognizer
    ) {
        let isContentGate = gate === contentGate
        var systemContentPop: UIGestureRecognizer?
        if #available(iOS 26.0, *), isContentGate {
            systemContentPop = navigationController.interactiveContentPopGestureRecognizer
        }
        rebindSystemPopGestures(
            edge: navigationController.interactivePopGestureRecognizer,
            content: systemContentPop,
            requiring: gate
        )
        if isContentGate {
            prioritiseSystemEdgePop(
                navigationController.interactivePopGestureRecognizer,
                overContentPansIn: owner?.viewIfLoaded
            )
        }
        requireContentBackGestures(in: navigationController.viewIfLoaded, toWaitFor: gate)
    }

    private func requireContentBackGestures(
        in ownerView: UIView?,
        toWaitFor gate: UIGestureRecognizer
    ) {
        guard let ownerView else { return }
        var hierarchyRoot = ownerView
        while let parent = hierarchyRoot.superview, !(parent is UIWindow) {
            hierarchyRoot = parent
        }
        var pendingViews = [hierarchyRoot]
        while let view = pendingViews.popLast() {
            pendingViews.append(contentsOf: view.subviews)
            for recogniser in view.gestureRecognizers ?? [] {
                guard isContentBackGesture(recogniser) else { continue }
                recogniser.require(toFail: gate)
            }
        }
    }

    private func rebindSystemPopGestures(
        edge: UIGestureRecognizer?,
        content: UIGestureRecognizer?,
        requiring gate: UIGestureRecognizer
    ) {
        let previous = uniqueGestures([edgeSystemPopGesture, contentSystemPopGesture])
        let current = uniqueGestures([edge, content])
        for recogniser in previous where !current.contains(where: { $0 === recogniser }) {
            recogniser.removeTarget(self, action: #selector(systemPopGestureDidChange(_:)))
        }
        for recogniser in current where !previous.contains(where: { $0 === recogniser }) {
            recogniser.require(toFail: gate)
            recogniser.addTarget(self, action: #selector(systemPopGestureDidChange(_:)))
        }

        edgeSystemPopGesture = edge
        contentSystemPopGesture = content
    }

    private func uniqueGestures(_ gestures: [UIGestureRecognizer?]) -> [UIGestureRecognizer] {
        var unique: [UIGestureRecognizer] = []
        for recogniser in gestures.compactMap({ $0 }) where !unique.contains(where: { $0 === recogniser }) {
            unique.append(recogniser)
        }
        return unique
    }

    private func installBackAction(on navigationOwner: UIViewController) {
        guard #available(iOS 16.0, *) else { return }
        if let bar = navigationController?.navigationBar {
            historyList.keepOff(in: bar) { [weak self] in self?.guardsAPageInTheStack == true }
        }
        let isFirst = isFirstInTheStack(navigationOwner)
        if let installedBackAction = installedBackActions.object(forKey: navigationOwner) {
            let isInstalled = navigationOwner.navigationItem.backAction === installedBackAction
            if isFirst, isInstalled { navigationOwner.navigationItem.backAction = nil }
            if isFirst || isInstalled { return }
        }
        let action = UIAction { [weak self, weak navigationOwner] _ in
            guard let self, let navigationOwner, self.isCurrent(navigationOwner) else { return }
            if let route = self.route {
                self.systemPopPermit?.clearVeto(for: route)
            }
            guard self.requestCurrentExit(on: navigationOwner, presentationDeferralToken: nil).allowsSystemPop
            else { return }
            self.onAuthorisedBackButtonPop?()
        }
        guard !isFirst else {
            installedBackActions.setObject(action, forKey: navigationOwner)
            return
        }
        navigationOwner.navigationItem.backAction = action
        // UINavigationItem copies the action; compare the installed instance on later updates.
        installedBackActions.setObject(navigationOwner.navigationItem.backAction, forKey: navigationOwner)
    }

    /// On a page above a guarded one, UIKit's list would remove the guarded page without asking.
    private var guardsAPageInTheStack: Bool {
        navigationController?.viewControllers.contains { page in
            installedBackActions.object(forKey: page) != nil && !(invalidationRequested && page === navigationOwner)
        } == true
    }

    /// UIKit draws a Back button for an action, also where there is no page to go back to. So the first page
    /// gets its action only when another page comes below it.
    private func isFirstInTheStack(_ page: UIViewController) -> Bool {
        navigationController?.viewControllers.first === page
    }

    /// Leaves an action that something else installed later.
    @discardableResult
    private func removeBackAction(from page: UIViewController?) -> Bool {
        guard let page, let action = installedBackActions.object(forKey: page) else { return false }
        installedBackActions.removeObject(forKey: page)
        if page.navigationItem.backAction == nil, isFirstInTheStack(page) { return true }
        guard page.navigationItem.backAction === action else { return false }
        page.navigationItem.backAction = nil
        return true
    }

    public func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        if gestureRecognizer === contentGate { return true }
        guard gestureRecognizer === leadingEdgeGate else {
            return !preflightSystemGesture().allowsSystemPop
        }

        leadingEdgeGate?.cancelsTouchesInView = false
        leadingEdgeDeferredResponse?.cancel()
        let token = UUID().uuidString
        let preflight = preflightSystemGesture(presentationDeferralToken: token)
        guard !preflight.allowsSystemPop else { return false }
        if let route = preflight.route {
            let deferredResponse = leadingEdgeDeferredResponse ?? CobraDeferredExitResponse(
                onRelease: { [weak self] route, token in
                    self?.releaseDeferredResponse(route: route, token: token)
                },
                onCancel: { [weak self] route, token in
                    self?.cancelDeferredResponse(route: route, token: token)
                }
            )
            deferredResponse.deferResponse(route: route, token: token)
            leadingEdgeDeferredResponse = deferredResponse
            leadingEdgeGate?.cancelsTouchesInView = true
        }
        return true
    }

    private func preflightSystemGesture(
        presentationDeferralToken: String? = nil
    ) -> CobraSystemPopPreflight {
        guard let navigationOwner else {
            return .allow
        }
        guard isCurrent(navigationOwner) else {
            return .allow
        }
        // The first page has nothing to go back to, so a swipe there asks nobody.
        guard !invalidationRequested, !isFirstInTheStack(navigationOwner) else {
            return .allow
        }
        revokeActivePermit()
        activeSystemPopGestureID = nil
        guard let route, requestOuterPop != nil else {
            return .allow
        }
        systemPopPermit?.clearVeto(for: route)
        let preflight = requestCurrentExit(on: navigationOwner, presentationDeferralToken: presentationDeferralToken)
        if preflight.allowsSystemPop {
            pendingGestureRoute = preflight.route
        } else {
            pendingGestureRoute = nil
            if let route = preflight.route { systemPopPermit?.issueVeto(for: route) }
        }
        return preflight
    }

    private func requestCurrentExit(
        on navigationOwner: UIViewController,
        presentationDeferralToken: String?
    ) -> CobraSystemPopPreflight {
        guard isCurrent(navigationOwner), !invalidationRequested,
              let route, let bridgeLifetime, let requestOuterPop
        else { return CobraSystemPopPreflight(allowsSystemPop: false, route: nil) }
        let allowed = requestOuterPop(presentationDeferralToken)
        // A policy callback may synchronously replace or retire its own native entry.
        guard isCurrent(navigationOwner), !invalidationRequested,
              self.route == route, self.bridgeLifetime == bridgeLifetime
        else { return CobraSystemPopPreflight(allowsSystemPop: false, route: nil) }
        return CobraSystemPopPreflight(allowsSystemPop: allowed, route: route)
    }

    public func gestureRecognizer(
        _ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
    ) -> Bool {
        guard gestureRecognizer === contentGate else { return false }
        return otherGestureRecognizer !== edgeSystemPopGesture &&
            otherGestureRecognizer !== contentSystemPopGesture
    }

    @objc private func gateDidChange(_ gestureRecognizer: UIGestureRecognizer) {
        guard gestureRecognizer === leadingEdgeGate else { return }
        switch gestureRecognizer.state {
        case .ended:
            guard let pan = gestureRecognizer as? UIPanGestureRecognizer, let view = pan.view else {
                leadingEdgeDeferredResponse?.cancel()
                return
            }
            if CobraBackGestureIntent.completes(
                translation: pan.translation(in: view).x,
                velocity: pan.velocity(in: view).x,
                width: view.bounds.width,
                rightToLeft: view.effectiveUserInterfaceLayoutDirection == .rightToLeft
            ) {
                leadingEdgeDeferredResponse?.releaseWhenGestureSettles()
            } else {
                leadingEdgeDeferredResponse?.cancel()
            }
        case .cancelled, .failed:
            leadingEdgeDeferredResponse?.cancel()
        default:
            break
        }
    }

    @objc private func systemPopGestureDidChange(_ gestureRecognizer: UIGestureRecognizer) {
        guard gestureRecognizer === edgeSystemPopGesture || gestureRecognizer === contentSystemPopGesture else {
            return
        }
        let gestureID = ObjectIdentifier(gestureRecognizer)
        switch gestureRecognizer.state {
        case .began:
            guard
                activeSystemPopGestureID == nil,
                let route = pendingGestureRoute,
                let systemPopPermit
            else { return }
            let token = systemPopPermit.issue(for: route) { [weak self, weak systemPopPermit] route, token in
                guard let self, let systemPopPermit else { return }
                self.permitDidConsume(route: route, token: token, permit: systemPopPermit)
            }
            activePermit = (route, token, systemPopPermit)
            activeSystemPopGestureID = gestureID
            pendingGestureRoute = nil
        case .cancelled, .failed:
            guard activeSystemPopGestureID == gestureID else { return }
            revokeActivePermit()
            activeSystemPopGestureID = nil
            pendingGestureRoute = nil
            finishInvalidationIfPossible()
        case .ended:
            guard activeSystemPopGestureID == gestureID else { return }
            observeInteractiveTransitionCompletion(for: gestureID)
        default:
            break
        }
    }

    private func revokeActivePermit() {
        guard let activePermit else { return }
        activePermit.permit.revoke(route: activePermit.route, token: activePermit.token)
        self.activePermit = nil
    }

    private func permitDidConsume(
        route: AnyHashable,
        token: Int,
        permit: CobraSystemPopPermit
    ) {
        guard
            let activePermit,
            activePermit.route == route,
            activePermit.token == token,
            activePermit.permit === permit
        else { return }
        self.activePermit = nil
        activeSystemPopGestureID = nil
        finishInvalidationIfPossible()
    }

    private func observeInteractiveTransitionCompletion(for gestureID: ObjectIdentifier) {
        guard let transitionCoordinator = navigationController?.transitionCoordinator else {
            return
        }
        transitionCoordinator.animate(alongsideTransition: nil) { [weak self] context in
            guard let self, self.activeSystemPopGestureID == gestureID else { return }
            self.activeSystemPopGestureID = nil
            if context.isCancelled {
                self.revokeActivePermit()
                self.finishInvalidationIfPossible()
            }
        }
    }

    private func finishInvalidationIfPossible() {
        guard
            invalidationRequested,
            invalidationBridgeLifetime == bridgeLifetime,
            activePermit == nil
        else { return }
        if let route {
            systemPopPermit?.clearVeto(for: route)
        }
        removeBackAction(from: navigationOwner)
        if !guardsAPageInTheStack { historyList.stop() }
        route = nil
        bridgeLifetime = nil
        navigationOwner = nil
        requestOuterPop = nil
        systemPopPermit = nil
        onAuthorisedBackButtonPop = nil
        pendingGestureRoute = nil
        invalidationRequested = false
        invalidationBridgeLifetime = nil
    }

    private func releaseDeferredResponse(route: AnyHashable, token: String) {
        onReleaseDeferredResponse(route, token)
    }

    private func cancelDeferredResponse(route: AnyHashable, token: String) {
        onCancelDeferredResponse(route, token)
    }

    private func isCurrent(_ navigationOwner: UIViewController) -> Bool {
        guard
            !retired,
            let navigationController,
            navigationController.topViewController === navigationOwner,
            self.navigationOwner === navigationOwner
        else { return false }
        return true
    }

}

@MainActor
private final class CobraSystemContentPopGate: UIGestureRecognizer {
    private let preflightSystemGesture: (String) -> CobraSystemPopPreflight
    private let prepareForGesture: () -> Void
    private let deferredResponse: CobraDeferredExitResponse
    private var startLocation: CGPoint?
    private var belongsToList = false
    private var motion = CobraBackGestureMotion()
    private var completedGesture = false

    init(
        preflightSystemGesture: @escaping (String) -> CobraSystemPopPreflight,
        prepareForGesture: @escaping () -> Void,
        releaseDeferredResponse: @escaping (AnyHashable, String) -> Void,
        cancelDeferredResponse: @escaping (AnyHashable, String) -> Void
    ) {
        self.preflightSystemGesture = preflightSystemGesture
        self.prepareForGesture = prepareForGesture
        self.deferredResponse = CobraDeferredExitResponse(
            onRelease: releaseDeferredResponse,
            onCancel: cancelDeferredResponse
        )
        super.init(target: nil, action: nil)
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        cancelsTouchesInView = false
        super.touchesBegan(touches, with: event)
        prepareForGesture()
        guard
            state == .possible,
            startLocation == nil,
            touches.count == 1,
            let touch = touches.first
        else {
            state = .failed
            return
        }
        let location = touch.location(in: view)
        startLocation = location
        if let view {
            belongsToList = CobraBackGestureIntent.belongsToList(at: location, touching: touch.view, in: view)
        }
        motion.record(x: location.x, at: touch.timestamp)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesMoved(touches, with: event)
        guard let touch = touches.first else { return }
        let currentLocation = touch.location(in: view)
        motion.record(x: currentLocation.x, at: touch.timestamp)
        guard state == .possible, let startLocation else { return }
        let horizontal = currentLocation.x - startLocation.x
        let vertical = currentLocation.y - startLocation.y
        let horizontalMagnitude = abs(horizontal)
        let verticalMagnitude = abs(vertical)

        guard max(horizontalMagnitude, verticalMagnitude) >= 8 else { return }

        if verticalMagnitude > horizontalMagnitude {
            state = .failed
            return
        }
        guard horizontalMagnitude > verticalMagnitude else { return }
        let isRightToLeft = view?.effectiveUserInterfaceLayoutDirection == .rightToLeft
        let isLeadingToTrailing = isRightToLeft ? horizontal < 0 : horizontal > 0
        guard isLeadingToTrailing else {
            state = .failed
            return
        }

        if belongsToList {
            // Nobody is asked. Begin all the same: a failed gate would release the system's own pops.
            state = .began
            return
        }
        let token = UUID().uuidString
        let preflight = preflightSystemGesture(token)
        if preflight.allowsSystemPop {
            state = .failed
        } else {
            if let route = preflight.route {
                deferredResponse.deferResponse(route: route, token: token)
            }
            cancelsTouchesInView = true
            state = .began
        }
    }

    override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool {
        return false
    }

    override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool {
        return false
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesEnded(touches, with: event)
        switch state {
        case .began, .changed:
            if let touch = touches.first, let startLocation, let view {
                if CobraBackGestureIntent.completes(
                    translation: touch.location(in: view).x - startLocation.x,
                    velocity: motion.velocity(at: touch.timestamp),
                    width: view.bounds.width,
                    rightToLeft: view.effectiveUserInterfaceLayoutDirection == .rightToLeft
                ) {
                    completedGesture = true
                    deferredResponse.releaseWhenGestureSettles()
                } else {
                    deferredResponse.cancel()
                }
            } else {
                deferredResponse.cancel()
            }
            state = .ended
        case .possible:
            state = .failed
        default:
            break
        }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesCancelled(touches, with: event)
        deferredResponse.cancel()
        switch state {
        case .began, .changed:
            state = .cancelled
        case .possible:
            state = .failed
        default:
            break
        }
    }

    override func reset() {
        if !completedGesture { deferredResponse.cancel() }
        super.reset()
        startLocation = nil
        belongsToList = false
        motion = CobraBackGestureMotion()
        completedGesture = false
    }

    func cancelDeferredResponse() {
        deferredResponse.cancel()
    }
}
