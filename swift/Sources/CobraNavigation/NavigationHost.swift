import UIKit

public struct CobraNavigationHostIdentity: Hashable {
    public let context: String
    public let mount: String
    public let tab: String?
    public init(context: String, mount: String, tab: String? = nil) {
        self.context = context; self.mount = mount; self.tab = tab
    }
}

public struct CobraNavigationEntryAddress: Hashable {
    public let host: CobraNavigationHostIdentity
    public let entryID: String
    public init(host: CobraNavigationHostIdentity, entryID: String) {
        self.host = host; self.entryID = entryID
    }
}

public struct CobraNavigationEntry: Hashable {
    public let id: String
    public let destination: String
    public let parentID: String?
    public init(id: String, destination: String, parentID: String?) {
        self.id = id; self.destination = destination; self.parentID = parentID
    }
}

public struct CobraNavigationRequestIdentity: Hashable {
    public let source: CobraNavigationEntryAddress
    public let operationID: String
    public init(source: CobraNavigationEntryAddress, operationID: String) {
        self.source = source; self.operationID = operationID
    }
}

public enum CobraNavigationOperation: Equatable {
    case push(CobraNavigationEntry)
    case pop(parentID: String)
    case replace(CobraNavigationEntry)
    /// Replace the managed history above the same retained root in one native transition.
    case replaceAboveRoot(CobraNavigationEntry)
}

public struct CobraNavigationRequest: Equatable {
    public let identity: CobraNavigationRequestIdentity
    public let operation: CobraNavigationOperation
    public init(identity: CobraNavigationRequestIdentity, operation: CobraNavigationOperation) {
        self.identity = identity; self.operation = operation
    }
}

public enum CobraNavigationOutcome: Equatable {
    case accepted(CobraNavigationRequestIdentity)
    case committed(CobraNavigationRequestIdentity, visible: CobraNavigationEntryAddress)
    case cancelled(CobraNavigationRequestIdentity)
    case rejected(CobraNavigationRequestIdentity)
}

/// Executes already-approved operations and observes actual native settlement.
/// Metadata belongs to physical controllers; the UINavigationController owns the only stack.
@MainActor
public final class CobraNavigationHost: NSObject, UINavigationControllerDelegate {
    public let identity: CobraNavigationHostIdentity
    private weak var navigationController: UINavigationController?
    private weak var rootController: UIViewController?
    weak var previousDelegate: UINavigationControllerDelegate?
    private weak var lastShown: UIViewController?
    private let entries = NSMapTable<UIViewController, EntryRecord>.weakToStrongObjects()
    private var usedEntryIDs: Set<String> = []
    private var usedRequests: Set<CobraNavigationRequestIdentity> = []
    private let makeController: (CobraNavigationEntry) -> UIViewController?
    private let onOutcome: (CobraNavigationOutcome) -> Void
    private var retired = false
    private var applying = false
    private var pending: Pending?
    /// Fills the stack while its root is shown in another column and no page is above that root.
    private var emptyPage: UIViewController?

    public init(
        identity: CobraNavigationHostIdentity,
        navigationController: UINavigationController,
        rootEntry: CobraNavigationEntry,
        makeController: @escaping (CobraNavigationEntry) -> UIViewController?,
        onOutcome: @escaping (CobraNavigationOutcome) -> Void
    ) {
        precondition(rootEntry.parentID == nil && navigationController.viewControllers.count == 1,
                     "Install a host on its actual root before pushing destinations")
        let replacedHost = navigationController.delegate as? CobraNavigationHost
        self.identity = identity
        self.navigationController = navigationController
        self.rootController = navigationController.viewControllers[0]
        self.previousDelegate = replacedHost != nil ? replacedHost?.previousDelegate : navigationController.delegate
        self.lastShown = navigationController.topViewController
        self.makeController = makeController
        self.onOutcome = onOutcome
        self.usedEntryIDs = [rootEntry.id]
        super.init()
        entries.setObject(EntryRecord(rootEntry), forKey: navigationController.viewControllers[0])
        navigationController.delegate = self
        // Install this owner before cancellation callbacks, which may install an even newer host.
        replacedHost?.retire()
    }

    public var visibleEntry: CobraNavigationEntryAddress? {
        guard live, let top = pages.last,
              let entry = entries.object(forKey: top)?.entry else { return nil }
        return CobraNavigationEntryAddress(host: identity, entryID: entry.id)
    }

    /// UIKit never finishes an animation that has not started when the stack moves to another column.
    var startsAnimationsAtOnce = false

    /// Called after UIKit showed a page, also when it closed several at once, which has no outcome.
    var onPageShown: (() -> Void)?

    /// Also while UIKit closes several pages at once, which is not a request.
    var isChanging: Bool { pending != nil || lastShown !== pages.last }

    /// The entries from the root to the visible one.
    var managedEntries: [CobraNavigationEntry] { pages.compactMap { entries.object(forKey: $0)?.entry } }

    /// The root and the pages above it, also while another column shows the root.
    private var pages: [UIViewController] {
        let stack = navigationController?.viewControllers ?? []
        guard let emptyPage, let rootController else { return stack }
        return [rootController] + stack.filter { $0 !== emptyPage }
    }

    private func stack(showing pages: [UIViewController]) -> [UIViewController] {
        guard let emptyPage else { return pages }
        return pages.count > 1 ? Array(pages.dropFirst()) : [emptyPage]
    }

    /// Takes the root out of the stack, so that another column can show it. The same pages stay open.
    func releaseRoot(leaving emptyPage: UIViewController) {
        rearrange { self.emptyPage = emptyPage }
    }

    /// Puts the root below the other pages again. No other controller may still hold it.
    func takeRootBack() {
        rearrange { self.emptyPage = nil }
    }

    private func rearrange(_ change: () -> Void) {
        guard live, let navigation = navigationController else { return }
        var pages = pages
        // The change below can end this request, and the app may then start another one.
        let interrupted = pending
        // UIKit's stack is not reliable while it ends a swipe.
        if let pending, pending.isUndecided { pages = pending.expected + [pending.source] }
        change()
        let ending = navigation.transitionCoordinator
        let native = stack(showing: pages)
        // Its bridge would take it away only when that page is on top, and by then UIKit has drawn a Back button.
        if let first = native.first { CobraBackEscape.removeAction(from: first) }
        navigation.setViewControllers(native, animated: false)
        // This ends a transition that was running, and UIKit may not report the page it led to.
        guard let interrupted else {
            DispatchQueue.main.async { [weak self] in
                guard let self, live, pending == nil else { return }
                lastShown = self.pages.last
                onPageShown?()
            }
            return
        }
        let settle = { [weak self, weak navigation] in
            guard let self, let navigation, let shown = self.pages.last else { return }
            self.settle(interrupted, shown: shown, navigation: navigation)
        }
        // Until the transition has ended, UIKit may still change the stack.
        let waits = interrupted.isUndecided && ending?.animate(alongsideTransition: nil) { _ in
            DispatchQueue.main.async(execute: settle)
        } == true
        if !waits { DispatchQueue.main.async(execute: settle) }
    }

    public func execute(_ request: CobraNavigationRequest, animated: Bool = true) {
        guard live, pending == nil, !usedRequests.contains(request.identity),
              let navigation = navigationController,
              let source = pages.last,
              let current = entries.object(forKey: source)?.entry,
              request.identity.source == CobraNavigationEntryAddress(host: identity, entryID: current.id)
        else { onOutcome(.rejected(request.identity)); return }
        let before = pages
        let target: UIViewController
        let expected: [UIViewController]
        let createdEntry: CobraNavigationEntry?
        switch request.operation {
        case .push(let entry):
            guard entry.parentID == current.id, !usedEntryIDs.contains(entry.id), unused(entry.id, in: before),
                  let controller = makeController(entry), !before.contains(where: { $0 === controller })
            else { onOutcome(.rejected(request.identity)); return }
            target = controller
            createdEntry = entry
            expected = before + [controller]
        case .replace(let entry):
            guard before.count > 1, entry.parentID == current.parentID,
                  !usedEntryIDs.contains(entry.id), unused(entry.id, in: before),
                  let controller = makeController(entry), !before.contains(where: { $0 === controller })
            else { onOutcome(.rejected(request.identity)); return }
            target = controller
            createdEntry = entry
            expected = Array(before.dropLast()) + [controller]
        case .replaceAboveRoot(let entry):
            guard let root = before.first, root === rootController,
                  before.allSatisfy({ entries.object(forKey: $0) != nil }),
                  let retained = entries.object(forKey: root)?.entry,
                  entry.parentID == retained.id, !usedEntryIDs.contains(entry.id), unused(entry.id, in: before),
                  let controller = makeController(entry), !before.contains(where: { $0 === controller })
            else { onOutcome(.rejected(request.identity)); return }
            target = controller
            createdEntry = entry
            expected = [root, controller]
        case .pop(let parentID):
            guard before.count > 1, current.parentID == parentID,
                  let parent = before.dropLast().last,
                  entries.object(forKey: parent)?.entry.id == parentID
            else { onOutcome(.rejected(request.identity)); return }
            target = parent
            createdEntry = nil
            expected = Array(before.dropLast())
        }
        guard live, pending == nil, !usedRequests.contains(request.identity),
              sameStack(before, pages),
              entries.object(forKey: source)?.entry == current else {
            onOutcome(.rejected(request.identity)); return
        }
        if let createdEntry { entries.setObject(EntryRecord(createdEntry), forKey: target) }
        let admitted = Pending(request: request, source: source, target: target, expected: expected)
        pending = admitted
        usedRequests.insert(request.identity)
        applying = true
        onOutcome(.accepted(request.identity))
        guard live, pending === admitted, sameStack(before, pages) else {
            applying = false
            if pending === admitted { finish(.cancelled(request.identity)) }
            return
        }
        if let createdEntry { usedEntryIDs.insert(createdEntry.id) }
        let native = stack(showing: expected)
        switch request.operation {
        // Another first page in the column is a new selection. An animation would show it as a push that Back can undo.
        case _ where native.first !== navigation.viewControllers.first:
            navigation.setViewControllers(native, animated: false)
        case .push: navigation.pushViewController(target, animated: animated)
        case .replace, .replaceAboveRoot: navigation.setViewControllers(native, animated: animated)
        case .pop: navigation.popViewController(animated: animated)
        }
        if startsAnimationsAtOnce { navigation.view.layoutIfNeeded() }
        applying = false
        if let shown = admitted.shown { settle(admitted, shown: shown, navigation: navigation) }
    }

    /// Revoke authority before callbacks, including a callback which installs a replacement host.
    public func retire() {
        retire(returningToRoot: false)
    }

    /// Context teardown removes only this live host's managed stack and reports no feature result.
    public func retireReturningToRoot() {
        retire(returningToRoot: true)
    }

    private func retire(returningToRoot: Bool) {
        guard !retired else { return }
        let navigation = navigationController
        let before = pages
        let ownsStack = returningToRoot && live && before.first === rootController &&
            before.allSatisfy { entries.object(forKey: $0) != nil }
        retired = true
        let abandoned = pending
        pending = nil
        if let navigation, navigation.delegate === self {
            navigation.delegate = previousDelegate
            if ownsStack, before.count > 1, let rootController, sameStack(before, pages) {
                navigation.setViewControllers(stack(showing: [rootController]), animated: false)
            }
        }
        if let abandoned { onOutcome(.cancelled(abandoned.request.identity)) }
    }

    public func navigationController(_ navigationController: UINavigationController,
                                     willShow viewController: UIViewController, animated: Bool) {
        let page = page(for: viewController)
        if live, pending == nil, let source = lastShown, source !== page,
           let current = entries.object(forKey: source)?.entry,
           let parent = entries.object(forKey: page)?.entry,
           current.parentID == parent.id,
           navigationController.topViewController === viewController,
           !navigationController.viewControllers.contains(where: { $0 === source }) {
            let request = CobraNavigationRequest(
                identity: CobraNavigationRequestIdentity(
                    source: CobraNavigationEntryAddress(host: identity, entryID: current.id),
                    operationID: UUID().uuidString
                ), operation: .pop(parentID: parent.id)
            )
            let admitted = Pending(request: request, source: source, target: page, expected: pages)
            pending = admitted
            if let swipe = navigationController.transitionCoordinator, swipe.initiallyInteractive {
                admitted.isUndecided = true
                // Later, because UIKit also ends a swipe right before it changes the layout.
                swipe.notifyWhenInteractionChanges { _ in DispatchQueue.main.async { admitted.isUndecided = false } }
            }
            onOutcome(.accepted(request.identity))
        }
        previousDelegate?.navigationController?(navigationController, willShow: viewController, animated: animated)
    }

    public func navigationController(_ navigationController: UINavigationController,
                                     didShow viewController: UIViewController, animated: Bool) {
        if live, navigationController.topViewController === viewController {
            let page = page(for: viewController)
            lastShown = page
            if let admitted = pending {
                admitted.shown = page
                if !applying { settle(admitted, shown: page, navigation: navigationController) }
            }
            if pending == nil { onPageShown?() }
        }
        previousDelegate?.navigationController?(navigationController, didShow: viewController, animated: animated)
    }

    public override func responds(to selector: Selector!) -> Bool {
        super.responds(to: selector) || previousDelegate?.responds(to: selector) == true
    }

    public override func forwardingTarget(for selector: Selector!) -> Any? {
        if previousDelegate?.responds(to: selector) == true { return previousDelegate }
        return super.forwardingTarget(for: selector)
    }

    private var live: Bool { !retired && navigationController?.delegate === self }

    /// The empty page stands for the root, which another column shows.
    private func page(for shown: UIViewController) -> UIViewController {
        shown === emptyPage ? rootController ?? shown : shown
    }

    private func unused(_ id: String, in stack: [UIViewController]) -> Bool {
        !stack.contains { entries.object(forKey: $0)?.entry.id == id }
    }

    private func sameStack(_ lhs: [UIViewController], _ rhs: [UIViewController]) -> Bool {
        lhs.count == rhs.count && zip(lhs, rhs).allSatisfy { $0 === $1 }
    }

    private func settle(_ admitted: Pending, shown: UIViewController, navigation: UINavigationController) {
        guard pending === admitted, live else { return }
        if shown === admitted.target, sameStack(admitted.expected, pages),
           let entry = entries.object(forKey: shown)?.entry {
            finish(.committed(admitted.request.identity,
                              visible: CobraNavigationEntryAddress(host: identity, entryID: entry.id)))
        } else { finish(.cancelled(admitted.request.identity)) }
    }

    private func finish(_ outcome: CobraNavigationOutcome) {
        pending = nil
        lastShown = pages.last
        onOutcome(outcome)
    }

    private final class EntryRecord {
        let entry: CobraNavigationEntry
        init(_ entry: CobraNavigationEntry) { self.entry = entry }
    }

    private final class Pending {
        /// A Back swipe whose finger is still down. Its page stays when the layout changes.
        var isUndecided = false
        let request: CobraNavigationRequest
        let source: UIViewController
        let target: UIViewController
        let expected: [UIViewController]
        var shown: UIViewController?
        init(request: CobraNavigationRequest, source: UIViewController, target: UIViewController,
             expected: [UIViewController]) {
            self.request = request; self.source = source; self.target = target; self.expected = expected
        }
    }
}
