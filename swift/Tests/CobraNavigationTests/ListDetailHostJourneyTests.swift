@testable import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class ListDetailHostJourneyTests: XCTestCase {
    private let list = UIViewController()
    private let empty = UIViewController()
    private let container = UIViewController()
    private let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 1000, height: 700))
    private var made: [String: UIViewController] = [:]
    private var bridges: [String: AnyView] = [:]
    private var onMake: (() -> Void)?
    private var onOutcome: ((CobraNavigationOutcome) -> Void)?
    private var asked: [CobraNavigationEntryAddress] = []
    private var answer: (@MainActor (Bool) -> Void)?
    private var selections: [String?] = []
    private var host: CobraListDetailHost!

    private var split: UISplitViewController { host.splitViewController }
    private var stack: [UIViewController] { made.values.lazy.compactMap(\.navigationController).first?.viewControllers ?? [] }
    private var visible: String? {
        host.navigation.managedEntries.last { $0.id == host.navigation.visibleEntry?.entryID }?.destination
    }

    override func setUp() async throws {
        host = CobraListDetailHost(
            identity: CobraNavigationHostIdentity(context: "test", mount: "list-detail"),
            list: list, listEntry: CobraNavigationEntry(id: "list", destination: "list", parentID: nil),
            emptyDetail: empty,
            makeController: { [unowned self] entry in
                let page = bridges[entry.destination].map { UIHostingController(rootView: $0) } ?? UIViewController()
                made[entry.destination] = page
                onMake?()
                return page
            },
            mayLeaveDetail: { [unowned self] in asked.append($0); answer = $1 },
            onSelectionChange: { [unowned self] in selections.append($0?.destination) },
            onOutcome: { [weak self] in self?.onOutcome?($0) }
        )
        container.addChild(split)
        container.view.addSubview(split.view)
        split.view.frame = window.bounds
        split.didMove(toParent: container)
        container.setOverrideTraitCollection(UITraitCollection(horizontalSizeClass: .regular), forChild: split)
        window.rootViewController = container
        window.isHidden = false
        try await until { !self.split.isCollapsed && self.list.view.window != nil }
    }

    override func tearDown() async throws {
        host.retire()
        window.isHidden = true
        window.rootViewController = nil
        host = nil
    }

    func testAWideWindowShowsTheEmptyPageUntilAnItemIsSelected() async throws {
        XCTAssertNotNil(empty.view.window)
        XCTAssertEqual(visible, "list")
        try await select("a")
        XCTAssertNotNil(list.view.window)
        XCTAssertNotNil(made["a"]?.view.window)
        XCTAssertEqual(stack, [made["a"]], "the first detail has nothing to go back to")
        XCTAssertTrue(asked.isEmpty)
    }

    func testTheSamePagesStayOpenWhenTheLayoutChanges() async throws {
        try await select("a")
        try await open("deeper")
        let pages = try [XCTUnwrap(made["a"]), XCTUnwrap(made["deeper"])]
        for _ in 1...2 {
            try await show(narrow: true)
            XCTAssertEqual(stack, [list] + pages)
            XCTAssertEqual(visible, "deeper")
            try await show(narrow: false)
            XCTAssertEqual(stack, pages)
            XCTAssertNotNil(list.view.window)
            XCTAssertEqual(visible, "deeper")
        }
        XCTAssertEqual(made.count, 2)
        XCTAssertEqual(selections, ["a"])
    }

    func testAGuardedDetailHasABackActionOnlyWhenTheListIsBelowIt() async throws {
        let registry = CobraSystemBackGateRegistry(
            onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
        )
        bridges["gate"] = AnyView(CobraSystemBackBridge(
            route: "gate", registry: registry, requestOuterPop: { _ in false },
            systemPopPermit: CobraSystemPopPermit(), onAuthorisedBackButtonPop: {}
        ))
        bridges["child"] = AnyView(CobraChildSystemBackBridge(requestOuterPop: { false }, onAuthorisedBack: {}))
        for name in ["gate", "child"] {
            try await select(name, asking: host.selection != nil)
            let item = try XCTUnwrap(made[name]).navigationItem
            try await show(narrow: false)
            XCTAssertNil(item.backAction, "UIKit would draw a Back button for it")
            for _ in 1...2 {
                try await show(narrow: true)
                XCTAssertNotNil(item.backAction, name)
                try await show(narrow: false)
                XCTAssertNil(item.backAction, name)
            }
            try await show(narrow: true)
            try await open("above " + name)
            try await show(narrow: false)
            XCTAssertNil(item.backAction, "gone before the page above it closes")
            try await show(narrow: true)
            try XCTUnwrap(made[name]?.navigationController).popViewController(animated: false)
            try await until { self.visible == name && item.backAction != nil }
            try await show(narrow: false)
        }
    }

    func testANarrowWindowShowsTheListWhenNothingIsSelected() async throws {
        try await show(narrow: true)
        XCTAssertNotNil(list.view.window)
        XCTAssertNil(empty.view.window)
        try await show(narrow: false)
        XCTAssertNotNil(empty.view.window)
        XCTAssertEqual(selections, [])
    }

    func testBackToTheListInANarrowWindowClearsTheSelection() async throws {
        try await select("a")
        try await show(narrow: true)
        try XCTUnwrap(made["a"]?.navigationController).popViewController(animated: false)
        try await until { self.selections == ["a", nil] }
        XCTAssertNil(host.selection)
        try await show(narrow: false)
        XCTAssertNotNil(empty.view.window)
        try await select("a")
        XCTAssertTrue(asked.isEmpty, "there was no detail to leave")
    }

    func testClosingSeveralPagesAtOnceClearsTheSelection() async throws {
        try await select("a")
        try await open("deeper")
        try await show(narrow: true)
        // As the list of earlier screens does, which opens when Back is held.
        try XCTUnwrap(made["a"]?.navigationController).popToRootViewController(animated: false)
        try await until { self.selections == ["a", nil] }
        try await select("a")
    }

    func testAnItemSelectedWhileAPageIsMadeIsIgnored() async throws {
        onMake = { [unowned self] in host.select("b") }
        try await select("a")
        XCTAssertTrue(asked.isEmpty)
        XCTAssertNil(made["b"])
    }

    func testAnItemSelectedWhileAPageAboveTheDetailIsMadeIsIgnored() async throws {
        try await select("a")
        onMake = { [unowned self] in
            onMake = nil
            host.select("b")
            answer?(true)
        }
        try await open("deeper")
        XCTAssertTrue(asked.isEmpty)
        XCTAssertNil(made["b"])
        XCTAssertEqual(stack, [made["a"], made["deeper"]])
        XCTAssertEqual(selections, ["a"])
    }

    func testARequestStartedAfterAnInterruptedOneIsReportedWhenItsAnimationEnds() async throws {
        try await select("a")
        let originalDelegate = split.delegate
        let splitObserver = SplitDelegateObserver(wrapping: originalDelegate)
        split.delegate = splitObserver
        defer { split.delegate = originalDelegate }
        for narrow in [true, false] {
            let navigation = try XCTUnwrap(made["a"]?.navigationController)
            let first = "first, narrow: \(narrow)", second = "second, narrow: \(narrow)"
            var ended: [String] = []
            var firstTransition: UIViewControllerTransitionCoordinator?
            onOutcome = { [unowned self] outcome in
                switch outcome {
                case .committed(let request, _): ended.append(request.operationID)
                case .cancelled(let request), .rejected(let request): ended.append(request.operationID + " failed")
                case .accepted: return
                }
                if ended.count == 1 {
                    XCTAssertEqual(split.isCollapsed, narrow, "the layout changed while the first page was opening")
                    XCTAssertFalse(navigation.transitionCoordinator === firstTransition, "the first transition has ended")
                    push(second)
                }
            }
            push(first)
            XCTAssertNotEqual(split.isCollapsed, narrow, "the layout has not changed yet")
            XCTAssertTrue(ended.isEmpty, "the first page has not finished before the layout changes")
            XCTAssertTrue(host.navigation.isChanging, "the first page is changing")
            let started = try XCTUnwrap(navigation.transitionCoordinator, "the first page is moving before the layout changes")
            firstTransition = started
            XCTAssertTrue(started.isAnimated, "the first page opens with an animation")
            XCTAssertTrue(started.viewController(forKey: .to) === made[first], "the active transition is opening the first page")
            var firstTransitionCompleted = false
            var applyingLayoutChange = false
            var completedDuringLayoutChange = false
            var insideLayoutPass = false
            let attachedCompletion = started.animate(alongsideTransition: nil) { _ in
                firstTransitionCompleted = true
                completedDuringLayoutChange = applyingLayoutChange
                XCTAssertTrue(insideLayoutPass, "the first native transition ended synchronously inside the same layout pass")
                XCTAssertTrue(applyingLayoutChange, "the first native transition ended synchronously inside the split layout change")
                XCTAssertTrue(ended.isEmpty, "the first page had not reported an outcome before its native transition ended")
            }
            XCTAssertTrue(attachedCompletion, "attached completion observer to the first native transition")
            var layoutChangedDuringFirstTransition = false
            var splitDidApplyLayoutChange = false
            splitObserver.onWillLayoutChange = { [unowned self] collapsing in
                XCTAssertTrue(insideLayoutPass, "the split collapse or expansion started synchronously during the layout pass")
                XCTAssertEqual(collapsing, narrow, "observed the expected collapse or expansion")
                XCTAssertNotEqual(split.isCollapsed, narrow, "the split has not collapsed or expanded before its handler runs")
                XCTAssertFalse(firstTransitionCompleted, "the layout changed before the first native transition completed")
                XCTAssertTrue(ended.isEmpty, "the first page had not ended when the layout changed")
                XCTAssertTrue(navigation.transitionCoordinator === started, "the first native transition was still active when the layout changed")
                applyingLayoutChange = true
                layoutChangedDuringFirstTransition = true
            }
            splitObserver.onAfterLayoutHandler = { _ in
                applyingLayoutChange = false
            }
            splitObserver.onDidLayoutChange = { [unowned self] collapsed in
                XCTAssertTrue(insideLayoutPass, "the split finished collapsing or expanding synchronously in the same layout pass")
                XCTAssertEqual(collapsed, narrow, "observed the split finishing the expected collapse or expansion")
                XCTAssertEqual(split.isCollapsed, narrow, "the split applied the requested layout")
                XCTAssertTrue(layoutChangedDuringFirstTransition, "the split handler ran before didCollapse/didExpand")
                XCTAssertTrue(completedDuringLayoutChange, "the first native transition was interrupted by the split layout change itself")
                splitDidApplyLayoutChange = true
            }
            defer {
                splitObserver.onWillLayoutChange = nil
                splitObserver.onAfterLayoutHandler = nil
                splitObserver.onDidLayoutChange = nil
            }
            // Before UIKit has started the animation of the first page by itself.
            // UIKit runs the collapse/expand delegate method (which synchronously rearranges the stack and interrupts `started`)
            // and `didCollapse`/`didExpand` in one synchronous layout pass before the runloop yields.
            insideLayoutPass = true
            setNarrow(narrow)
            window.layoutIfNeeded()
            insideLayoutPass = false
            splitObserver.onWillLayoutChange = nil
            splitObserver.onAfterLayoutHandler = nil
            splitObserver.onDidLayoutChange = nil
            XCTAssertEqual(split.isCollapsed, narrow, "the split already applied the new layout before yielding the runloop")
            XCTAssertTrue(layoutChangedDuringFirstTransition, "the layout changed while the first native transition was active")
            XCTAssertTrue(completedDuringLayoutChange, "the first native transition completed synchronously inside the split layout change")
            XCTAssertTrue(splitDidApplyLayoutChange, "the split actually collapsed or expanded synchronously in the same pass")
            XCTAssertTrue(ended.isEmpty, "the first outcome is reported asynchronously after the synchronous layout pass")
            try await until { !ended.isEmpty }
            try await Task.sleep(nanoseconds: 100_000_000)
            XCTAssertNotNil(navigation.transitionCoordinator, "the second page is still moving")
            XCTAssertEqual(ended, [first])
            try await until { ended.count > 1 && navigation.transitionCoordinator == nil }
            XCTAssertEqual(ended, [first, second])
            XCTAssertEqual(visible, second)
            XCTAssertNotNil(made[second]?.view.window)
            XCTAssertFalse(host.navigation.isChanging)
            XCTAssertEqual(split.isCollapsed, narrow)
            onOutcome = nil
        }
    }

    func testARetiredHostLeavesTheLayoutToUIKit() async throws {
        try await select("a")
        try await show(narrow: true)
        host.retire()
        for narrow in [false, true] {
            setNarrow(narrow)
            try await until { self.split.isCollapsed == narrow }
            window.layoutIfNeeded()
        }
        XCTAssertEqual(stack, [list, made["a"]])
    }

    func testAJumpToTheListCountsWhenTheLayoutChangesDuringIt() async throws {
        try await select("a")
        try await open("deeper")
        try await show(narrow: true)
        let navigation = try XCTUnwrap(made["a"]?.navigationController)
        navigation.popToRootViewController(animated: true)
        navigation.view.layoutIfNeeded()
        setNarrow(false)
        try await until { self.host.selection == nil && !self.host.navigation.isChanging }
        XCTAssertNotNil(empty.view.window)
        try await select("a")
    }

    func testAnAnswerDuringAJumpToTheListOpensNothing() async throws {
        try await select("a")
        try await open("deeper")
        try await show(narrow: true)
        host.select("b")
        try XCTUnwrap(made["a"]?.navigationController).popToRootViewController(animated: true)
        answer?(true)
        host.select("c")
        XCTAssertEqual(asked.count, 1)
        try await until { self.selections == ["a", nil] }
        try await Task.sleep(nanoseconds: 200_000_000)
        XCTAssertNil(made["b"])
        XCTAssertNil(made["c"])
    }

    func testAnAnswerAfterTheSplitViewWasRemovedOpensNothing() async throws {
        try await select("a")
        host.select("b")
        split.willMove(toParent: nil)
        split.view.removeFromSuperview()
        split.removeFromParent()
        answer?(true)
        try await Task.sleep(nanoseconds: 200_000_000)
        XCTAssertNil(made["b"])
        XCTAssertEqual(host.selection?.destination, "a")
    }

    func testAnAnswerAfterItsContainerWasRemovedOpensNothing() async throws {
        try await select("a")
        host.select("b")
        window.rootViewController = UIViewController()
        answer?(true)
        try await Task.sleep(nanoseconds: 200_000_000)
        XCTAssertNil(made["b"])
    }

    func testThePageOfAnUnfinishedBackSwipeStaysWhenTheLayoutChanges() async throws {
        let swipe = SwipeDelegate()
        host.navigation.previousDelegate = swipe
        bridges["a"] = AnyView(CobraChildSystemBackBridge(requestOuterPop: { true }, onAuthorisedBack: {}))
        try await select("a")
        let navigation = try XCTUnwrap(made["a"]?.navigationController)
        // UIKit asks only once which methods its delegate has.
        navigation.delegate = nil
        navigation.delegate = host.navigation
        for goesOn in [false, true] {
            try await show(narrow: true)
            swipe.isOn = true
            navigation.popViewController(animated: true)
            navigation.view.layoutIfNeeded()
            XCTAssertEqual(navigation.transitionCoordinator?.isInteractive, true)
            setNarrow(false)
            for narrow in [true, false] {
                try await Task.sleep(nanoseconds: 30_000_000)
                setNarrow(narrow)
            }
            if goesOn { swipe.interaction.finish() } else { swipe.interaction.cancel() }
            swipe.isOn = false
            try await until { !self.split.isCollapsed && !self.host.navigation.isChanging }
            try await Task.sleep(nanoseconds: 500_000_000)
            XCTAssertEqual(stack, [made["a"]], "goes on: \(goesOn)")
            XCTAssertEqual(visible, "a")
            XCTAssertNotNil(made["a"]?.view.window)
            XCTAssertNil(made["a"]?.navigationItem.backAction)
            XCTAssertNotNil(list.view.window)
        }
        XCTAssertEqual(selections, ["a"])
        try await select("b", asking: true)
    }

    func testBackCountsWhenTheLayoutChangesDuringItsAnimation() async throws {
        let swipe = SwipeDelegate()
        host.navigation.previousDelegate = swipe
        for isSwipe in [false, true] {
            try await select("a")
            let navigation = try XCTUnwrap(made["a"]?.navigationController)
            navigation.delegate = nil
            navigation.delegate = host.navigation
            try await show(narrow: true)
            swipe.isOn = isSwipe
            navigation.popViewController(animated: true)
            navigation.view.layoutIfNeeded()
            if isSwipe { swipe.interaction.finish() }
            try await Task.sleep(nanoseconds: 50_000_000)
            XCTAssertNotNil(navigation.transitionCoordinator, "the page is still moving")
            setNarrow(false)
            swipe.isOn = false
            try await until { !self.split.isCollapsed && !self.host.navigation.isChanging }
            try await Task.sleep(nanoseconds: 300_000_000)
            XCTAssertNil(host.selection, "swipe: \(isSwipe)")
            XCTAssertEqual(navigation.viewControllers, [empty])
            XCTAssertNotNil(empty.view.window)
            XCTAssertNotNil(list.view.window)
        }
    }

    func testAGuardedPageAboveTheDetailAsksInBothLayouts() async throws {
        var requests = 0
        var allows = false
        bridges["guarded"] = AnyView(CobraChildSystemBackBridge(
            requestOuterPop: { requests += 1; return allows },
            onAuthorisedBack: { [unowned self] in execute(.pop(parentID: host.selection!.id)) }
        ))
        try await select("a")
        for narrow in [true, false] {
            let parent = try XCTUnwrap(host.navigation.visibleEntry)
            execute(.push(CobraNavigationEntry(id: UUID().uuidString, destination: "guarded", parentID: parent.entryID)))
            try await until { self.visible == "guarded" }
            try await show(narrow: !narrow)
            try await show(narrow: narrow)
            let item = try XCTUnwrap(made["guarded"]).navigationItem
            try await until { item.backAction != nil }
            requests = 0
            for answer in [false, true] {
                allows = answer
                UIButton(type: .system, primaryAction: item.backAction).sendActions(for: .primaryActionTriggered)
                if answer { try await until { self.visible == "a" && !self.host.navigation.isChanging } } else { XCTAssertEqual(visible, "guarded") }
            }
            XCTAssertEqual(requests, 2, "narrow: \(narrow)")
        }
    }

    func testClosingTheDetailInAWideWindowShowsTheEmptyPage() async throws {
        try await select("a")
        execute(.pop(parentID: "list"))
        try await until { self.empty.view.window != nil && self.visible == "list" }
        XCTAssertEqual(selections, ["a", nil])
    }

    func testTheAppDecidesWhetherAnotherItemOpens() async throws {
        try await select("a")
        let page = host.navigation.visibleEntry
        host.select("b")
        XCTAssertEqual(asked, [page])
        answer?(false)
        XCTAssertEqual(host.selection?.destination, "a")
        host.select("b")
        XCTAssertEqual(asked.count, 2)
        answer?(true)
        try await until { self.host.selection?.destination == "b" }
        XCTAssertEqual(stack, [made["b"]])
        XCTAssertEqual(selections, ["a", "b"])
    }

    func testOneQuestionAtATimeWhichCountsOnce() async throws {
        try await select("a")
        host.select("b")
        host.select("c")
        XCTAssertEqual(asked.count, 1)
        try await show(narrow: true)
        let first = answer
        first?(true)
        try await until { self.host.selection?.destination == "b" }
        XCTAssertEqual(stack, [list, made["b"]], "the question survived the change of the layout")
        host.select("c")
        first?(true)
        XCTAssertEqual(visible, "b", "an old answer cannot answer the new question")
        answer?(true)
        try await until { self.host.selection?.destination == "c" }
    }

    func testAnAnswerWhileAPageOpensCountsWhenItIsOpen() async throws {
        try await select("a")
        host.select("b")
        let source = try XCTUnwrap(host.navigation.visibleEntry)
        host.navigation.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: "deeper"),
            operation: .push(CobraNavigationEntry(id: "deeper", destination: "deeper", parentID: source.entryID))
        ))
        XCTAssertTrue(host.navigation.isChanging)
        answer?(true)
        XCTAssertNil(made["b"])
        try await until { self.host.selection?.destination == "b" }
        XCTAssertEqual(stack, [made["b"]])
        XCTAssertEqual(asked.count, 1)
    }

    func testAnItemSelectedWhileAPageOpensAsksNothing() async throws {
        try await select("a")
        let source = try XCTUnwrap(host.navigation.visibleEntry)
        host.navigation.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: "deeper"),
            operation: .push(CobraNavigationEntry(id: "deeper", destination: "deeper", parentID: source.entryID))
        ))
        host.select("b")
        XCTAssertTrue(asked.isEmpty)
        try await until { self.visible == "deeper" }
    }

    func testAnAnswerAfterTheDetailHasGoneDoesNothing() async throws {
        try await select("a")
        try await show(narrow: true)
        host.select("b")
        let late = answer
        try XCTUnwrap(made["a"]?.navigationController).popViewController(animated: false)
        try await until { self.host.selection == nil }
        late?(true)
        XCTAssertEqual(visible, "list")
        try await select("c")
        host.select("b")
        let retired = answer
        host.retire()
        retired?(true)
        XCTAssertNil(made["b"])
        XCTAssertEqual(host.selection?.destination, "c")
    }

    func testTheOpenItemIsNotOpenedAgain() async throws {
        try await select("a")
        try await open("deeper")
        host.select("a")
        XCTAssertTrue(asked.isEmpty)
        XCTAssertEqual(visible, "deeper")
    }

    func testAPageThatWasOpeningIsOpenAfterTheLayoutChanged() async throws {
        try await show(narrow: true)
        host.select("a")
        setNarrow(false)
        try await until { !self.split.isCollapsed && self.made["a"]?.viewIfLoaded?.window != nil && self.host.selection != nil }
        XCTAssertEqual(stack, [made["a"]])
        try await select("b", asking: true)
        XCTAssertEqual(selections, ["a", "b"], "the host is ready for the next request")
    }

    private func select(_ destination: String, asking: Bool = false) async throws {
        host.select(destination)
        if asking { answer?(true) }
        try await until { self.host.selection?.destination == destination && self.visible == destination }
    }

    private func open(_ destination: String) async throws {
        let parent = try XCTUnwrap(host.navigation.visibleEntry)
        execute(.push(CobraNavigationEntry(id: destination, destination: destination, parentID: parent.entryID)))
        try await until { self.visible == destination }
    }

    /// With an animation.
    private func push(_ destination: String) {
        guard let source = host.navigation.visibleEntry else { return XCTFail("no page is visible") }
        host.navigation.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: destination),
            operation: .push(CobraNavigationEntry(id: destination, destination: destination, parentID: source.entryID))
        ))
    }

    private func execute(_ operation: CobraNavigationOperation) {
        guard let source = host.navigation.visibleEntry else { return XCTFail("no page is visible") }
        host.navigation.execute(CobraNavigationRequest(
            identity: CobraNavigationRequestIdentity(source: source, operationID: UUID().uuidString), operation: operation
        ), animated: false)
    }

    private func setNarrow(_ narrow: Bool) {
        container.setOverrideTraitCollection(
            UITraitCollection(horizontalSizeClass: narrow ? .compact : .regular), forChild: split
        )
    }

    private func show(narrow: Bool) async throws {
        setNarrow(narrow)
        try await until { self.split.isCollapsed == narrow && self.host.navigation.visibleEntry != nil }
        window.layoutIfNeeded()
        try await Task.sleep(nanoseconds: 100_000_000)
    }

    private func until(_ condition: @escaping () -> Bool, line: UInt = #line) async throws {
        for _ in 0..<500 {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("timed out", line: line)
        throw CancellationError()
    }
}

/// A Back swipe whose finger the test controls.
private final class SwipeDelegate: NSObject, UINavigationControllerDelegate, UIViewControllerAnimatedTransitioning {
    private(set) var interaction = UIPercentDrivenInteractiveTransition()
    var isOn = false

    func navigationController(
        _ navigationController: UINavigationController, animationControllerFor operation: UINavigationController.Operation,
        from fromVC: UIViewController, to toVC: UIViewController
    ) -> UIViewControllerAnimatedTransitioning? { isOn ? self : nil }

    func navigationController(
        _ navigationController: UINavigationController,
        interactionControllerFor animationController: UIViewControllerAnimatedTransitioning
    ) -> UIViewControllerInteractiveTransitioning? {
        interaction = UIPercentDrivenInteractiveTransition()
        return interaction
    }

    func transitionDuration(using context: UIViewControllerContextTransitioning?) -> TimeInterval { 0.2 }

    func animateTransition(using context: UIViewControllerContextTransitioning) {
        guard let from = context.view(forKey: .from), let to = context.view(forKey: .to) else { return }
        context.containerView.insertSubview(to, belowSubview: from)
        UIView.animate(withDuration: 0.2, animations: { from.alpha = 0 }) { _ in
            from.alpha = 1
            context.completeTransition(!context.transitionWasCancelled)
        }
    }
}

@MainActor
private final class SplitDelegateObserver: NSObject, UISplitViewControllerDelegate {
    private weak var wrapped: UISplitViewControllerDelegate?
    var onWillLayoutChange: ((Bool) -> Void)?
    var onAfterLayoutHandler: ((Bool) -> Void)?
    var onDidLayoutChange: ((Bool) -> Void)?

    init(wrapping wrapped: UISplitViewControllerDelegate?) {
        self.wrapped = wrapped
    }

    func splitViewController(
        _ splitViewController: UISplitViewController,
        topColumnForCollapsingToProposedTopColumn proposedTopColumn: UISplitViewController.Column
    ) -> UISplitViewController.Column {
        onWillLayoutChange?(true)
        defer { onAfterLayoutHandler?(true) }
        return wrapped?.splitViewController?(
            splitViewController,
            topColumnForCollapsingToProposedTopColumn: proposedTopColumn
        ) ?? proposedTopColumn
    }

    func splitViewController(
        _ splitViewController: UISplitViewController,
        displayModeForExpandingToProposedDisplayMode proposedDisplayMode: UISplitViewController.DisplayMode
    ) -> UISplitViewController.DisplayMode {
        onWillLayoutChange?(false)
        defer { onAfterLayoutHandler?(false) }
        return wrapped?.splitViewController?(
            splitViewController,
            displayModeForExpandingToProposedDisplayMode: proposedDisplayMode
        ) ?? proposedDisplayMode
    }

    func splitViewControllerDidCollapse(_ svc: UISplitViewController) {
        wrapped?.splitViewControllerDidCollapse?(svc)
        onDidLayoutChange?(true)
    }

    func splitViewControllerDidExpand(_ svc: UISplitViewController) {
        wrapped?.splitViewControllerDidExpand?(svc)
        onDidLayoutChange?(false)
    }
}
