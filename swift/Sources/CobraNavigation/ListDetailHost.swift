import UIKit

/// Shows a list beside the detail of its selected item, or one of them at a time when there is no room for both.
///
/// Put `splitViewController` in your app. Open and close pages above the detail with `navigation`.
/// The list, the detail and the pages above it stay open while the layout changes.
@MainActor
public final class CobraListDetailHost: NSObject {
    /// UIKit decides when there is room for two columns. Keep this object as its delegate.
    public let splitViewController = UISplitViewController(style: .doubleColumn)
    /// The list is the root, and the detail is the page above it, in both layouts.
    public private(set) var navigation: CobraNavigationHost!
    /// The entry of the open detail.
    public private(set) var selection: CobraNavigationEntry?

    private let list: UIViewController
    private let emptyDetail: UIViewController
    private let mayLeaveDetail: @MainActor (CobraNavigationEntryAddress, @escaping @MainActor (Bool) -> Void) -> Void
    private let onSelectionChange: (CobraNavigationEntry?) -> Void
    private let listColumn = UINavigationController()
    /// Holds the pages in both layouts: beside the list, or with the list at its root.
    private let pages: UINavigationController
    private var question: UUID?
    /// The item that may open, once no other page is opening or closing.
    private var allowed: String?
    private var retired = false
    /// True while the app makes a page.
    private var isMaking = false

    /// - Parameters:
    ///   - emptyDetail: the page beside the list while no item is selected.
    ///   - makeController: makes the detail for an entry whose destination was given to `select(_:)`, and the
    ///     pages that you open above it with `navigation`.
    ///   - mayLeaveDetail: asks whether the visible page may close, because another item was selected. Call the
    ///     closure once with the answer, at once or later. Back does not ask here: use a Back bridge.
    ///   - onSelectionChange: gets the entry of the new detail, or nil after Back to the list.
    public init(
        identity: CobraNavigationHostIdentity,
        list: UIViewController,
        listEntry: CobraNavigationEntry,
        emptyDetail: UIViewController,
        makeController: @escaping (CobraNavigationEntry) -> UIViewController?,
        mayLeaveDetail: @escaping @MainActor (CobraNavigationEntryAddress, @escaping @MainActor (Bool) -> Void) -> Void = { $1(true) },
        onSelectionChange: @escaping (CobraNavigationEntry?) -> Void = { _ in },
        onOutcome: @escaping (CobraNavigationOutcome) -> Void = { _ in }
    ) {
        self.list = list
        self.emptyDetail = emptyDetail
        self.mayLeaveDetail = mayLeaveDetail
        self.onSelectionChange = onSelectionChange
        pages = UINavigationController(rootViewController: list)
        super.init()
        navigation = CobraNavigationHost(
            identity: identity, navigationController: pages, rootEntry: listEntry,
            makeController: { [weak self] entry in
                // The app can open another page while it makes this one.
                let isInner = self?.isMaking ?? false
                self?.isMaking = true
                defer { self?.isMaking = isInner }
                return makeController(entry)
            },
            onOutcome: { [weak self] outcome in
                if case .committed = outcome { self?.updateSelection() }
                onOutcome(outcome)
                DispatchQueue.main.async { self?.openAllowed() }
            }
        )
        navigation.startsAnimationsAtOnce = true
        navigation.onPageShown = { [weak self] in
            self?.updateSelection()
            DispatchQueue.main.async { self?.openAllowed() }
        }
        splitViewController.delegate = self
        splitViewController.preferredDisplayMode = .oneBesideSecondary
        splitViewController.preferredSplitBehavior = .tile
        // A wide window shows both parts, so nothing hides the list.
        splitViewController.presentsWithGesture = false
        splitViewController.displayModeButtonVisibility = .never
        splitViewController.setViewController(listColumn, for: .primary)
        splitViewController.setViewController(UINavigationController(), for: .compact)
        showListBesidePages()
    }

    /// Opens the detail of an item. Does nothing when that item is already open, while an earlier call still
    /// waits for the answer of `mayLeaveDetail`, or while a page is made, opens or closes.
    public func select(_ destination: String) {
        guard !retired, !isMaking, question == nil, !navigation.isChanging, selection?.destination != destination,
              let visible = navigation.visibleEntry else { return }
        guard selection != nil else { return open(destination) }
        let question = UUID()
        self.question = question
        mayLeaveDetail(visible) { [weak self] allowed in
            guard let self, self.question == question, self.allowed == nil else { return }
            guard allowed, self.isInApp else { return self.question = nil }
            self.allowed = destination
            self.openAllowed()
        }
    }

    /// Ends the host. Call this when you remove `splitViewController` from your app. A later answer or call does nothing.
    public func retire() {
        guard !retired else { return }
        retired = true
        endQuestion()
        splitViewController.delegate = nil
        navigation.retire()
    }

    private func openAllowed() {
        guard let destination = allowed, !navigation.isChanging else { return }
        endQuestion()
        if isInApp { open(destination) }
    }

    /// False once the app has removed the split view, or what it is in. A tab that is not in front, and a page below
    /// a full screen one, have no window themselves.
    private var isInApp: Bool {
        var top: UIViewController = splitViewController
        while let parent = top.parent { top = parent }
        return top.viewIfLoaded?.window != nil || top.presentedViewController != nil
    }

    private func endQuestion() {
        question = nil
        allowed = nil
    }

    private func open(_ destination: String) {
        guard let source = navigation.visibleEntry, let root = navigation.managedEntries.first else { return }
        let entry = CobraNavigationEntry(id: UUID().uuidString, destination: destination, parentID: root.id)
        navigation.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: UUID().uuidString),
            operation: selection == nil ? .push(entry) : .replaceAboveRoot(entry)
        ))
    }

    private func updateSelection() {
        let selected = navigation.managedEntries.dropFirst().first
        guard selected != selection else { return }
        selection = selected
        endQuestion()
        onSelectionChange(selected)
    }

    private func showListBesidePages() {
        navigation.releaseRoot(leaving: emptyDetail)
        listColumn.setViewControllers([list], animated: false)
        splitViewController.setViewController(pages, for: .secondary)
    }

    private func showListBelowPages() {
        listColumn.setViewControllers([UIViewController()], animated: false)
        navigation.takeRootBack()
        splitViewController.setViewController(pages, for: .compact)
    }
}

/// The whole stack moves between the columns, rather than its pages. So the host, the Back bridges and the
/// keyboard keep working with the same navigation controller. UIKit calls both methods before it changes the layout.
extension CobraListDetailHost: UISplitViewControllerDelegate {
    public func splitViewController(
        _ splitViewController: UISplitViewController,
        topColumnForCollapsingToProposedTopColumn proposedTopColumn: UISplitViewController.Column
    ) -> UISplitViewController.Column {
        splitViewController.setViewController(UINavigationController(), for: .secondary)
        showListBelowPages()
        return .compact
    }

    public func splitViewController(
        _ splitViewController: UISplitViewController,
        displayModeForExpandingToProposedDisplayMode proposedDisplayMode: UISplitViewController.DisplayMode
    ) -> UISplitViewController.DisplayMode {
        splitViewController.setViewController(UINavigationController(), for: .compact)
        showListBesidePages()
        return proposedDisplayMode
    }
}
