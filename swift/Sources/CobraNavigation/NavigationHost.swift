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
    private weak var previousDelegate: UINavigationControllerDelegate?
    private weak var lastShown: UIViewController?
    private let entries = NSMapTable<UIViewController, EntryRecord>.weakToStrongObjects()
    private var usedEntryIDs: Set<String> = []
    private var usedRequests: Set<CobraNavigationRequestIdentity> = []
    private let makeController: (CobraNavigationEntry) -> UIViewController?
    private let onOutcome: (CobraNavigationOutcome) -> Void
    private var retired = false
    private var applying = false
    private var pending: Pending?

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
        guard live, let top = navigationController?.topViewController,
              let entry = entries.object(forKey: top)?.entry else { return nil }
        return CobraNavigationEntryAddress(host: identity, entryID: entry.id)
    }

    public func execute(_ request: CobraNavigationRequest, animated: Bool = true) {
        guard live, pending == nil, !usedRequests.contains(request.identity),
              let navigation = navigationController,
              let source = navigation.topViewController,
              let current = entries.object(forKey: source)?.entry,
              request.identity.source == CobraNavigationEntryAddress(host: identity, entryID: current.id)
        else { onOutcome(.rejected(request.identity)); return }
        let before = navigation.viewControllers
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
              sameStack(before, navigation.viewControllers),
              entries.object(forKey: source)?.entry == current else {
            onOutcome(.rejected(request.identity)); return
        }
        if let createdEntry { entries.setObject(EntryRecord(createdEntry), forKey: target) }
        let admitted = Pending(request: request, source: source, target: target, expected: expected)
        pending = admitted
        usedRequests.insert(request.identity)
        applying = true
        onOutcome(.accepted(request.identity))
        guard live, pending === admitted, sameStack(before, navigation.viewControllers) else {
            applying = false
            if pending === admitted { finish(.cancelled(request.identity)) }
            return
        }
        if let createdEntry { usedEntryIDs.insert(createdEntry.id) }
        switch request.operation {
        case .push: navigation.pushViewController(target, animated: animated)
        case .replace, .replaceAboveRoot: navigation.setViewControllers(expected, animated: animated)
        case .pop: navigation.popViewController(animated: animated)
        }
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
        let before = navigation?.viewControllers ?? []
        let ownsStack = returningToRoot && live && before.first === rootController &&
            before.allSatisfy { entries.object(forKey: $0) != nil }
        retired = true
        let abandoned = pending
        pending = nil
        if let navigation, navigation.delegate === self {
            navigation.delegate = previousDelegate
            if ownsStack, before.count > 1, let rootController, sameStack(before, navigation.viewControllers) {
                navigation.setViewControllers([rootController], animated: false)
            }
        }
        if let abandoned { onOutcome(.cancelled(abandoned.request.identity)) }
    }

    public func navigationController(_ navigationController: UINavigationController,
                                     willShow viewController: UIViewController, animated: Bool) {
        if live, pending == nil, let source = lastShown, source !== viewController,
           let current = entries.object(forKey: source)?.entry,
           let parent = entries.object(forKey: viewController)?.entry,
           current.parentID == parent.id,
           navigationController.topViewController === viewController,
           !navigationController.viewControllers.contains(where: { $0 === source }) {
            let request = CobraNavigationRequest(
                identity: CobraNavigationRequestIdentity(
                    source: CobraNavigationEntryAddress(host: identity, entryID: current.id),
                    operationID: UUID().uuidString
                ), operation: .pop(parentID: parent.id)
            )
            pending = Pending(request: request, source: source, target: viewController,
                              expected: navigationController.viewControllers)
            onOutcome(.accepted(request.identity))
        }
        previousDelegate?.navigationController?(navigationController, willShow: viewController, animated: animated)
    }

    public func navigationController(_ navigationController: UINavigationController,
                                     didShow viewController: UIViewController, animated: Bool) {
        if live, navigationController.topViewController === viewController {
            lastShown = viewController
            if let admitted = pending {
                admitted.shown = viewController
                if !applying { settle(admitted, shown: viewController, navigation: navigationController) }
            }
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

    private func unused(_ id: String, in stack: [UIViewController]) -> Bool {
        !stack.contains { entries.object(forKey: $0)?.entry.id == id }
    }

    private func sameStack(_ lhs: [UIViewController], _ rhs: [UIViewController]) -> Bool {
        lhs.count == rhs.count && zip(lhs, rhs).allSatisfy { $0 === $1 }
    }

    private func settle(_ admitted: Pending, shown: UIViewController, navigation: UINavigationController) {
        guard pending === admitted, live else { return }
        if shown === admitted.target, sameStack(admitted.expected, navigation.viewControllers),
           let entry = entries.object(forKey: shown)?.entry {
            finish(.committed(admitted.request.identity,
                              visible: CobraNavigationEntryAddress(host: identity, entryID: entry.id)))
        } else { finish(.cancelled(admitted.request.identity)) }
    }

    private func finish(_ outcome: CobraNavigationOutcome) {
        pending = nil
        lastShown = navigationController?.topViewController
        onOutcome(outcome)
    }

    private final class EntryRecord {
        let entry: CobraNavigationEntry
        init(_ entry: CobraNavigationEntry) { self.entry = entry }
    }

    private final class Pending {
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
