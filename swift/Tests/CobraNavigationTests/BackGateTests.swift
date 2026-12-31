@testable import CobraNavigation
import UIKit
import XCTest

@MainActor
final class BackGateTests: XCTestCase {
    func testBlockedGestureIntentAccountsForTravelMomentumAndLayoutDirection() {
        XCTAssertFalse(CobraBackGestureIntent.completes(translation: 140, velocity: 0, width: 400, rightToLeft: false))
        XCTAssertTrue(CobraBackGestureIntent.completes(translation: 300, velocity: 0, width: 400, rightToLeft: false))
        XCTAssertTrue(CobraBackGestureIntent.completes(translation: 100, velocity: 750, width: 400, rightToLeft: false))
        XCTAssertFalse(CobraBackGestureIntent.completes(translation: 100, velocity: -750, width: 400, rightToLeft: false))
        XCTAssertTrue(CobraBackGestureIntent.completes(translation: -100, velocity: -750, width: 400, rightToLeft: true))
        XCTAssertFalse(CobraBackGestureIntent.completes(translation: 300, velocity: 0, width: 0, rightToLeft: false))
    }

    func testRecordedDirtyEditorFlicksAtBothPhoneWidths() {
        // Touch positions in points and timestamps in seconds from the two simulator traces.
        func completes(width: CGFloat, samples: [(x: CGFloat, time: TimeInterval)]) -> Bool {
            var motion = CobraBackGestureMotion()
            for sample in samples { motion.record(x: sample.x, at: sample.time) }
            let release = samples[samples.count - 1]
            return CobraBackGestureIntent.completes(
                translation: release.x - samples[0].x, velocity: motion.velocity(at: release.time),
                width: width, rightToLeft: false
            )
        }

        XCTAssertFalse(completes(width: 440, samples: [(4.33, 0), (17.67, 0.31667), (22, 0.33333)]))
        XCTAssertTrue(completes(width: 440, samples: [
            (4.33, 0), (16.67, 0.31667), (30.67, 0.33333), (42.67, 0.35), (44, 0.36667)
        ]))
        XCTAssertFalse(completes(width: 402, samples: [(4, 0), (17.33, 0.31667), (20, 0.33333)]))
        XCTAssertTrue(completes(width: 402, samples: [
            (4, 0), (16.33, 0.31621), (30.33, 0.33315), (40.33, 0.35)
        ]))
    }

    func testReleaseVelocityDropsMomentumAfterAHoldStopOrReversal() {
        var motion = CobraBackGestureMotion()
        motion.record(x: 0, at: 0)
        motion.record(x: 20, at: 0.02)
        XCTAssertEqual(motion.velocity(at: 0.02), 1000, accuracy: 0.01)

        motion.record(x: 18, at: 0.04)
        XCTAssertEqual(motion.velocity(at: 0.04), -100, accuracy: 0.01)
        motion.record(x: 18, at: 0.05)
        XCTAssertEqual(motion.velocity(at: 0.05), 0)
        motion.record(x: 23, at: 0.06)
        XCTAssertEqual(motion.velocity(at: 0.06), 500, accuracy: 0.01)
        XCTAssertEqual(motion.velocity(at: 0.17), 0)
    }

    func testADragBelongsToAListOnlyWhileItCanScrollBack() {
        for rightToLeft in [false, true] {
            let fixture = ListFixture(rightToLeft: rightToLeft)
            for (distance, expected) in [(0, false), (0.5, false), (1, true), (600, true)] as [(CGFloat, Bool)] {
                fixture.scroll(fromStart: distance)
                XCTAssertEqual(fixture.belongsToList(), expected, "\(distance) from the start, rtl \(rightToLeft)")
            }
            fixture.list.contentInset = UIEdgeInsets(top: 0, left: 20, bottom: 0, right: 30)
            fixture.list.systemInset = UIEdgeInsets(top: 0, left: 7, bottom: 0, right: 11)
            for (distance, expected) in [(0, false), (0.5, false), (1, true)] as [(CGFloat, Bool)] {
                fixture.scroll(fromStart: distance)
                XCTAssertEqual(fixture.belongsToList(), expected, "\(distance) from the inset, rtl \(rightToLeft)")
            }
        }
    }

    func testADragNearTheLeadingEdgeNeverBelongsToAList() {
        for rightToLeft in [false, true] {
            let fixture = ListFixture(rightToLeft: rightToLeft)
            fixture.scroll(fromStart: 600)
            XCTAssertFalse(fixture.belongsToList(fromEdge: 24), "rtl \(rightToLeft)")
            XCTAssertTrue(fixture.belongsToList(fromEdge: 25), "rtl \(rightToLeft)")
        }
    }

    func testADragDoesNotBelongToAListThatCannotTakeIt() {
        let fixture = ListFixture(rightToLeft: false)
        fixture.scroll(fromStart: 600)
        fixture.list.isScrollEnabled = false
        XCTAssertFalse(fixture.belongsToList())
        fixture.list.isScrollEnabled = true
        XCTAssertTrue(fixture.belongsToList())
        fixture.list.panGestureRecognizer.isEnabled = false
        XCTAssertFalse(fixture.belongsToList())
    }

    func testAListIsFoundInsideAVerticalListWhichAloneNeverTakesTheDrag() {
        let fixture = ListFixture(rightToLeft: false)
        let column = UIScrollView(frame: fixture.container.bounds)
        column.contentSize = CGSize(width: 400, height: 3000)
        column.contentOffset.y = 500
        column.addSubview(fixture.list)
        fixture.container.addSubview(column)
        XCTAssertFalse(fixture.belongsToList())
        fixture.scroll(fromStart: 600)
        XCTAssertTrue(fixture.belongsToList())
        XCTAssertFalse(CobraBackGestureIntent.belongsToList(
            at: CGPoint(x: 200, y: 100), touching: column, in: fixture.container))
    }

    func testADragNeverBelongsToAVerticalListThatBouncesSideways() {
        for rightToLeft in [false, true] {
            let fixture = ListFixture(rightToLeft: rightToLeft)
            fixture.list.alwaysBounceHorizontal = true
            for width in [1, 400] as [CGFloat] {
                fixture.list.contentSize = CGSize(width: width, height: 3000)
                for bounce in [-60, -1, 1, 60] as [CGFloat] {
                    fixture.list.contentOffset.x = bounce
                    XCTAssertFalse(fixture.belongsToList(), "\(width) wide, \(bounce) from rest, rtl \(rightToLeft)")
                }
            }
        }
    }

    func testAListMustHaveMoreThanHalfAPointOfSidewaysScrollWithAdjustedInsets() {
        for rightToLeft in [false, true] {
            let fixture = ListFixture(rightToLeft: rightToLeft)
            fixture.list.contentInset = UIEdgeInsets(top: 0, left: 20, bottom: 0, right: 30)
            fixture.list.systemInset = UIEdgeInsets(top: 0, left: 7, bottom: 0, right: 11)
            let adjustedHorizontalInset = fixture.list.adjustedContentInset.left + fixture.list.adjustedContentInset.right
            for (range, expected) in [(0.5, false), (0.75, true)] as [(CGFloat, Bool)] {
                fixture.list.contentSize = CGSize(
                    width: fixture.list.bounds.width - adjustedHorizontalInset + range,
                    height: 200
                )
                // Deliberately past the far end (bounce) so remaining > 0.5 while testing the sideways-range limit.
                fixture.scroll(fromStart: 1)
                XCTAssertEqual(fixture.belongsToList(), expected, "range \(range), rtl \(rightToLeft)")
            }
        }
    }

    /// UIKit ignores the state of a gate without a real touch, so the UI tests check that these drags do not leave.
    func testBothGatesAskOnlyWhenADragDoesNotBelongToAList() throws {
        guard #available(iOS 26.0, *) else { throw XCTSkip("The content gates do not exist on this runtime") }
        var requests = 0
        let root = UIViewController(), owner = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.setViewControllers([root, owner], animated: false)
        let systemBackGate = makeGate(navigation)
        defer { systemBackGate.retire() }
        systemBackGate.configure(route: entry(), bridgeLifetime: UUID(), navigationOwner: owner,
                                 requestOuterPop: { _ in requests += 1; return true },
                                 systemPopPermit: CobraSystemPopPermit(), onAuthorisedBackButtonPop: {})
        let systemGate = try XCTUnwrap(navigation.view.gestureRecognizers?.first { $0.delegate === systemBackGate })
        let childGate = CobraChildContentPopGate(prepare: {}, allowsPop: { requests += 1; return true })
        navigation.view.addGestureRecognizer(childGate)
        let fixture = ListFixture(rightToLeft: false)
        owner.view.addSubview(fixture.container)

        for gate in [systemGate, childGate] {
            for (distance, asked) in [(600, 0), (0, 1)] as [(CGFloat, Int)] {
                fixture.scroll(fromStart: distance)
                requests = 0
                gate.reset()
                let touch = MovedTouch(fixture.list)
                gate.touchesBegan([touch], with: UIEvent())
                touch.point.x += 10
                gate.touchesMoved([touch], with: UIEvent())
                XCTAssertEqual(requests, asked, "\(type(of: gate)), \(distance) from the start")
            }
        }
    }

    private final class MovedTouch: UITouch {
        var point = CGPoint(x: 200, y: 100)
        private let touched: UIView
        init(_ touched: UIView) { self.touched = touched }
        override var view: UIView? { touched }
        override func location(in view: UIView?) -> CGPoint { point }
    }

    /// UIKit rounds an offset to whole pixels, so half a point would not be tested on every screen.
    private final class ExactOffsetScrollView: UIScrollView {
        private var exactOffset = CGPoint.zero
        /// What a safe area adds, so that the adjusted insets differ from the list's own.
        var systemInset = UIEdgeInsets.zero
        override var adjustedContentInset: UIEdgeInsets {
            UIEdgeInsets(top: contentInset.top + systemInset.top, left: contentInset.left + systemInset.left,
                         bottom: contentInset.bottom + systemInset.bottom, right: contentInset.right + systemInset.right)
        }
        override var contentOffset: CGPoint {
            get { exactOffset }
            set { exactOffset = newValue; super.contentOffset = newValue }
        }
    }

    /// A row of 1,200 points on a page of 400 points, touched on a view inside the row.
    @MainActor
    private final class ListFixture {
        let container = UIView(frame: CGRect(x: 0, y: 0, width: 400, height: 800))
        let list = ExactOffsetScrollView(frame: CGRect(x: 0, y: 0, width: 400, height: 200))
        private let tile = UIView(frame: CGRect(x: 0, y: 0, width: 1200, height: 200))
        private let rightToLeft: Bool

        init(rightToLeft: Bool) {
            self.rightToLeft = rightToLeft
            container.semanticContentAttribute = rightToLeft ? .forceRightToLeft : .forceLeftToRight
            list.contentSize = tile.bounds.size
            list.addSubview(tile)
            container.addSubview(list)
            scroll(fromStart: 0)
        }

        func scroll(fromStart distance: CGFloat) {
            list.contentOffset.x = rightToLeft
                ? list.contentSize.width - list.bounds.width + list.adjustedContentInset.right - distance
                : distance - list.adjustedContentInset.left
        }

        func belongsToList(fromEdge distance: CGFloat = 200) -> Bool {
            CobraBackGestureIntent.belongsToList(
                at: CGPoint(x: rightToLeft ? 400 - distance : distance, y: 100), touching: tile, in: container)
        }
    }

    private struct Entry: Hashable {
        let context: String
        let mount: String
        let id: Int
    }

    private func entry(_ id: Int = 1, context: String = "context", mount: String = "mount") -> AnyHashable {
        AnyHashable(Entry(context: context, mount: mount, id: id))
    }

    private func makeGate(_ navigation: UINavigationController) -> CobraSystemBackGate {
        CobraSystemBackGate(
            navigationController: navigation,
            onReleaseDeferredResponse: { _, _ in },
            onCancelDeferredResponse: { _, _ in }
        )
    }

    func testRepeatedConfigurationRetainsTheInstalledNativeAction() throws {
        let root = UIViewController()
        let owner = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.setViewControllers([root, owner], animated: false)
        let gate = makeGate(navigation)
        let currentEntry = entry()
        let lifetime = UUID()
        let permit = CobraSystemPopPermit()
        gate.configure(route: currentEntry, bridgeLifetime: lifetime, navigationOwner: owner,
                       requestOuterPop: { _ in true }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: {})
        let installed = try XCTUnwrap(owner.navigationItem.backAction)
        for _ in 0..<32 {
            gate.configure(route: currentEntry, bridgeLifetime: lifetime, navigationOwner: owner,
                           requestOuterPop: { _ in true }, systemPopPermit: permit,
                           onAuthorisedBackButtonPop: {})
            XCTAssertTrue(owner.navigationItem.backAction === installed)
        }
    }

    func testInstalledActionUsesCurrentCallbacksAndReturnsToTheExactRoot() throws {
        let root = UIViewController()
        let owner = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.setViewControllers([root, owner], animated: false)
        let gate = makeGate(navigation)
        let lifetime = UUID()
        let permit = CobraSystemPopPermit()
        var obsoleteCalls = 0
        var currentRequests = 0
        var currentPops = 0
        gate.configure(route: entry(), bridgeLifetime: lifetime, navigationOwner: owner,
                       requestOuterPop: { _ in obsoleteCalls += 1; return true }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: { obsoleteCalls += 1 })
        let button = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        gate.configure(route: entry(), bridgeLifetime: lifetime, navigationOwner: owner,
                       requestOuterPop: { _ in currentRequests += 1; return false }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: { currentPops += 1 })
        button.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(currentRequests, 1)
        XCTAssertEqual(currentPops, 0)
        XCTAssertTrue(navigation.topViewController === owner)

        gate.configure(route: entry(2), bridgeLifetime: lifetime, navigationOwner: owner,
                       requestOuterPop: { _ in currentRequests += 1; return true }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: {
                           currentPops += 1
                           navigation.popViewController(animated: false)
                       })
        button.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(currentRequests, 2)
        XCTAssertEqual(currentPops, 1)
        XCTAssertEqual(obsoleteCalls, 0)
        XCTAssertTrue(navigation.topViewController === root)
    }

    func testObsoleteActionAndInvalidationCannotPopTheReplacementOwner() throws {
        let root = UIViewController()
        let previous = UIViewController()
        let current = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.setViewControllers([root, previous], animated: false)
        let gate = makeGate(navigation)
        let permit = CobraSystemPopPermit()
        let previousLifetime = UUID()
        let currentLifetime = UUID()
        let previousEntry = entry()
        let currentEntry = entry(mount: "replacement")
        var requests = 0
        var pops = 0
        gate.configure(route: previousEntry, bridgeLifetime: previousLifetime, navigationOwner: previous,
                       requestOuterPop: { _ in requests += 1; return true }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: { pops += 1; navigation.popViewController(animated: false) })
        let obsoleteButton = UIButton(type: .system, primaryAction: try XCTUnwrap(previous.navigationItem.backAction))
        navigation.setViewControllers([root, current], animated: false)
        gate.configure(route: currentEntry, bridgeLifetime: currentLifetime, navigationOwner: current,
                       requestOuterPop: { _ in requests += 1; return true }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: { pops += 1; navigation.popViewController(animated: false) })
        obsoleteButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(requests, 0)
        XCTAssertEqual(pops, 0)
        XCTAssertTrue(navigation.topViewController === current)

        gate.invalidate(route: previousEntry, bridgeLifetime: previousLifetime, navigationOwner: previous)
        let currentButton = UIButton(type: .system, primaryAction: try XCTUnwrap(current.navigationItem.backAction))
        currentButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(requests, 1)
        XCTAssertEqual(pops, 1)
        XCTAssertTrue(navigation.topViewController === root)

        navigation.setViewControllers([root, current], animated: false)
        gate.configure(route: currentEntry, bridgeLifetime: currentLifetime, navigationOwner: current,
                       requestOuterPop: { _ in requests += 1; return true }, systemPopPermit: permit,
                       onAuthorisedBackButtonPop: { pops += 1; navigation.popViewController(animated: false) })
        gate.invalidate(route: currentEntry, bridgeLifetime: currentLifetime, navigationOwner: current)
        currentButton.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(requests, 1)
        XCTAssertEqual(pops, 1)
        XCTAssertTrue(navigation.topViewController === current)
    }

    func testRetiringRemovesTheActionFromEveryPage() {
        let (gate, _, pages) = guardPages(2)
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction != nil })
        gate.retire()
        for (index, page) in pages.enumerated() {
            XCTAssertNil(page.navigationItem.backAction, "page \(index + 1)")
        }
    }

    func testRetiringKeepsANewerActionAndRemovesTheOthers() throws {
        let (gate, _, pages) = guardPages(3)
        pages[0].navigationItem.backAction = UIAction { _ in }
        let newer = try XCTUnwrap(pages[0].navigationItem.backAction)
        gate.retire()
        XCTAssertTrue(pages[0].navigationItem.backAction === newer)
        XCTAssertNil(pages[1].navigationItem.backAction)
        XCTAssertNil(pages[2].navigationItem.backAction)
    }

    func testAReplacementKeepsBackFromUIKitOnLowerPagesUntilItIsRetired() throws {
        let navigation = makeCobraNavigationController(root: UIViewController())
        let first = makeRegistry(), second = makeRegistry(), third = makeRegistry()
        let pages = guardPages(4, of: navigation, with: try XCTUnwrap(first.gate(for: navigation)))
        pages[0].navigationItem.backAction = UIAction { _ in }
        let newer = try XCTUnwrap(pages[0].navigationItem.backAction)

        first.retire(replacedBy: second, startedBy: pages[3])
        second.retire(replacedBy: third, startedBy: pages[3])
        XCTAssertTrue(pages[0].navigationItem.backAction === newer)
        XCTAssertNotNil(pages[1].navigationItem.backAction)
        XCTAssertNotNil(pages[2].navigationItem.backAction)
        XCTAssertNil(pages[3].navigationItem.backAction, "its own bridge installs the next action")

        third.retire()
        XCTAssertTrue(pages[0].navigationItem.backAction === newer)
        XCTAssertNil(pages[1].navigationItem.backAction)
        XCTAssertNil(pages[2].navigationItem.backAction)
    }

    func testReplacementsKeepBackFromUIKitBelowAPageWithoutABridge() throws {
        for replacements in 1...2 {
            let navigation = makeCobraNavigationController(root: UIViewController())
            var registry = makeRegistry()
            let page = guardPages(1, of: navigation, with: try XCTUnwrap(registry.gate(for: navigation)))[0]
            navigation.pushViewController(UIViewController(), animated: false)

            for _ in 1...replacements {
                let next = makeRegistry()
                registry.retire(replacedBy: next, startedBy: navigation.topViewController)
                registry = next
            }
            XCTAssertNotNil(page.navigationItem.backAction, "\(replacements) replacements")

            navigation.popViewController(animated: false)
            XCTAssertNotNil(page.navigationItem.backAction, "\(replacements) replacements, the page is on top")
            let gate = try XCTUnwrap(registry.gate(for: navigation))
            XCTAssertFalse(gate.gestureRecognizerShouldBegin(UIPanGestureRecognizer()), "a swipe is UIKit's own")

            registry.retire()
            XCTAssertNil(page.navigationItem.backAction, "\(replacements) replacements, then retired")
        }
    }

    /// The page that was configured last can have left while the registry is replaced, also when a swipe may still bring it back.
    func testAReplacementKeepsBackFromUIKitAfterTheConfiguredPageLeft() throws {
        let navigation = makeCobraNavigationController(root: UIViewController())
        let first = makeRegistry(), second = makeRegistry()
        let pages = guardPages(2, of: navigation, with: try XCTUnwrap(first.gate(for: navigation)))
        navigation.popViewController(animated: false)
        first.retire(replacedBy: second, startedBy: pages[0])
        XCTAssertNotNil(pages[0].navigationItem.backAction, "the page now on top")
        XCTAssertNotNil(pages[1].navigationItem.backAction, "the page that left")
        second.retire()
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testAReplacementHandsNothingOnWithoutANavigationController() throws {
        let first = makeRegistry(), second = makeRegistry()
        var gate: CobraSystemBackGate?
        var pages: [UIViewController] = []
        weak var former: UINavigationController?
        try autoreleasepool {
            let navigation = makeCobraNavigationController(root: UIViewController())
            former = navigation
            gate = try XCTUnwrap(first.gate(for: navigation))
            pages = guardPages(2, of: navigation, with: gate!)
            navigation.setViewControllers([], animated: false)
        }
        XCTAssertNil(former)
        gate?.retire(replacedBy: second, startedBy: pages[1])
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testAPageThatOutlivesItsNavigationControllerIsGuardedAndReturnedInTheNextOne() throws {
        let first = makeRegistry(), second = makeRegistry()
        var page: UIViewController?
        try autoreleasepool {
            let navigation = makeCobraNavigationController(root: UIViewController())
            page = guardPages(1, of: navigation, with: try XCTUnwrap(first.gate(for: navigation)))[0]
            navigation.setViewControllers([], animated: false)
        }
        let item = try XCTUnwrap(page).navigationItem
        first.retire(replacedBy: second, startedBy: page)
        let old = item.backAction

        let next = makeCobraNavigationController(root: UIViewController())
        next.pushViewController(try XCTUnwrap(page), animated: false)
        configure(try XCTUnwrap(second.gate(for: next)), for: try XCTUnwrap(page), id: 1)
        XCTAssertNotNil(item.backAction)
        XCTAssertFalse(item.backAction === old)
        second.retire()
        XCTAssertNil(item.backAction)
    }

    func testRetiringReturnsBackOnAPageThatOutlivesItsNavigationController() throws {
        for keepsNewerAction in [false, true] {
            let registry = makeRegistry()
            var pages: [UIViewController] = []
            weak var former: UINavigationController?
            try autoreleasepool {
                let navigation = makeCobraNavigationController(root: UIViewController())
                former = navigation
                pages = guardPages(2, of: navigation, with: try XCTUnwrap(registry.gate(for: navigation)))
                navigation.setViewControllers([], animated: false)
            }
            XCTAssertNil(former)
            // The registry goes on in another stack, which makes it look through its gates.
            let next = makeCobraNavigationController(root: UIViewController())
            XCTAssertNotNil(registry.gate(for: next))
            if keepsNewerAction { pages[1].navigationItem.backAction = UIAction { _ in } }
            let newer = pages[1].navigationItem.backAction
            XCTAssertNotNil(newer)
            // The app shows a page again, in a stack where no bridge guards it.
            let other = makeCobraNavigationController(root: UIViewController())
            other.pushViewController(pages[0], animated: false)
            XCTAssertNotNil(pages[0].navigationItem.backAction)

            registry.retire()
            XCTAssertTrue(other.topViewController === pages[0])
            XCTAssertNil(pages[0].navigationItem.backAction)
            if keepsNewerAction {
                XCTAssertTrue(pages[1].navigationItem.backAction === newer)
            } else {
                XCTAssertNil(pages[1].navigationItem.backAction)
            }
        }
    }

    func testARegistryLetsGoOfAGateWithoutANavigationControllerAndPages() async throws {
        let registry = makeRegistry()
        // This stack has its gate from the start, so nothing makes a new one later.
        let next = makeCobraNavigationController(root: UIViewController())
        XCTAssertNotNil(registry.gate(for: next))
        weak var gate: CobraSystemBackGate?
        weak var gateOfAPageThatIsLeft: CobraSystemBackGate?
        var left: UIViewController?
        try autoreleasepool {
            let navigation = makeCobraNavigationController(root: UIViewController())
            gate = try XCTUnwrap(registry.gate(for: navigation))
            _ = guardPages(2, of: navigation, with: gate!)
            let other = makeCobraNavigationController(root: UIViewController())
            gateOfAPageThatIsLeft = try XCTUnwrap(registry.gate(for: other))
            left = guardPages(1, of: other, with: gateOfAPageThatIsLeft!)[0]
            other.setViewControllers([], animated: false)
        }
        let deadline = Date().addingTimeInterval(5)
        // UIKit lets go of the pages in a later turn of the run loop. Asking for the gate of the stack that is left drops the old one.
        while autoreleasepool(invoking: { gate != nil }), Date() < deadline {
            try await Task.sleep(nanoseconds: 20_000_000)
            _ = registry.gate(for: next)
        }
        XCTAssertNil(gate)
        XCTAssertNotNil(gateOfAPageThatIsLeft)
        XCTAssertNotNil(left?.navigationItem.backAction)
        registry.retire()
        XCTAssertNil(left?.navigationItem.backAction)
    }

    func testARegistryRetiresAGateThatItLetsGo() async throws {
        let registry = makeRegistry(), permit = CobraSystemPopPermit()
        let next = makeCobraNavigationController(root: UIViewController())
        var gate: CobraSystemBackGate?
        weak var page: UIViewController?
        try autoreleasepool {
            let navigation = makeCobraNavigationController(root: UIViewController())
            gate = try XCTUnwrap(registry.gate(for: navigation))
            let owner = UIViewController()
            page = owner
            navigation.pushViewController(owner, animated: false)
            gate?.configure(route: entry(), bridgeLifetime: UUID(), navigationOwner: owner,
                            requestOuterPop: { _ in true }, systemPopPermit: permit, onAuthorisedBackButtonPop: {})
        }
        permit.issueVeto(for: entry())
        let deadline = Date().addingTimeInterval(5)
        while autoreleasepool(invoking: { page != nil }), Date() < deadline {
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertNil(page)
        XCTAssertNotNil(registry.gate(for: next))
        XCTAssertFalse(permit.consumeVeto(for: entry()), "the gate that the test still holds has ended its work")
        XCTAssertNotNil(gate)
        registry.retire()
    }

    func testAReplacementGivesNothingToPagesInAnotherStack() throws {
        let navigation = makeCobraNavigationController(root: UIViewController())
        let other = makeCobraNavigationController(root: UIViewController())
        let first = makeRegistry(), second = makeRegistry(), third = makeRegistry()
        let pages = guardPages(3, of: navigation, with: try XCTUnwrap(first.gate(for: navigation)))
        let old = try XCTUnwrap(pages[1].navigationItem.backAction)
        navigation.popToViewController(pages[0], animated: false)
        other.pushViewController(pages[1], animated: false)
        other.pushViewController(pages[2], animated: false)
        XCTAssertTrue(pages[1].navigationItem.backAction === old, "the move leaves the action of the first registry")
        configure(try XCTUnwrap(third.gate(for: other)), for: pages[2], id: 3)
        // The action of the first registry is still installed there, so the guard of this stack needs its own.
        pages[2].navigationItem.backAction = nil
        configure(try XCTUnwrap(third.gate(for: other)), for: pages[2], id: 3)
        let newer = try XCTUnwrap(pages[2].navigationItem.backAction)

        first.retire(replacedBy: second, startedBy: pages[0])
        XCTAssertTrue(pages[2].navigationItem.backAction === newer)
        XCTAssertNil(pages[1].navigationItem.backAction, "no bridge guards it in its stack")
        XCTAssertNotNil(pages[0].navigationItem.backAction, "the page that stayed")
        second.retire()
        XCTAssertNil(pages[0].navigationItem.backAction)
        XCTAssertTrue(pages[2].navigationItem.backAction === newer)
        third.retire()
        XCTAssertNil(pages[2].navigationItem.backAction)
    }

    /// The bridges are the real ones, in the order in which SwiftUI may update them.
    func testAReplacementThatStartsAtALowerPageKeepsTheTopPageGuarded() throws {
        let stack = BridgedStack(registry: makeRegistry()), second = makeRegistry()

        stack.configure(0, with: second)
        let action = try XCTUnwrap(stack.pages[1].navigationItem.backAction, "guarded until its own bridge follows")
        run(action)
        XCTAssertEqual(stack.asked, [])
        XCTAssertTrue(stack.navigation.topViewController === stack.pages[1])

        stack.configure(1, with: second)
        run(try XCTUnwrap(stack.pages[1].navigationItem.backAction))
        XCTAssertEqual(stack.asked, [1])
        second.retire()
        XCTAssertTrue(stack.pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testAReplacementThatStartsAtTheTopPageGivesItOnlyTheActionOfItsOwnBridge() throws {
        let stack = BridgedStack(registry: makeRegistry()), second = makeRegistry()
        var installed = 0
        stack.pages[1].item.onBackAction = { action in
            guard let action else { return }
            installed += 1
            self.run(action)
        }
        stack.configure(1, with: second)
        XCTAssertEqual(installed, 1)
        XCTAssertEqual(stack.asked, [1], "the first action that the page gets already asks its bridge")
        run(try XCTUnwrap(stack.pages[0].navigationItem.backAction))
        XCTAssertEqual(stack.asked, [1], "the lower page waits for its own bridge")
        second.retire()
        XCTAssertTrue(stack.pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testAReplacementDuringAReplacementLeavesTheGuardOfTheLastRegistry() throws {
        let stack = BridgedStack(registry: makeRegistry()), second = makeRegistry(), third = makeRegistry()
        stack.pages[1].item.onBackAction = { action in
            guard action == nil else { return }
            stack.pages[1].item.onBackAction = nil
            stack.configure(1, with: third)
        }
        stack.configure(1, with: second)
        XCTAssertNil(stack.pages[1].item.onBackAction)
        XCTAssertNil(second.gate(for: stack.navigation), "the third registry has replaced it")
        run(try XCTUnwrap(stack.pages[1].navigationItem.backAction))
        XCTAssertEqual(stack.asked, [1])
        third.retire()
        XCTAssertTrue(stack.pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    private func run(_ action: UIAction) {
        UIButton(type: .system, primaryAction: action).sendActions(for: .primaryActionTriggered)
    }

    func testPagesThatCompareEqualKeepTheirOwnActions() throws {
        let navigation = makeCobraNavigationController(root: UIViewController())
        let gate = makeGate(navigation)
        let pages = [EqualPage(), EqualPage()]
        XCTAssertEqual(pages[0], pages[1])
        for (id, page) in pages.enumerated() {
            navigation.popToRootViewController(animated: false)
            navigation.pushViewController(page, animated: false)
            configure(gate, for: page, id: id)
            XCTAssertNotNil(page.navigationItem.backAction)
        }
        gate.retire()
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testStacksThatCompareEqualHaveTheirOwnGates() throws {
        let registry = makeRegistry()
        let stacks = [EqualStack(rootViewController: UIViewController()), EqualStack(rootViewController: UIViewController())]
        XCTAssertEqual(stacks[0], stacks[1])
        let gates = try stacks.map { try XCTUnwrap(registry.gate(for: $0)) }
        XCTAssertFalse(gates[0] === gates[1])
        let pages = zip(stacks, gates).map { guardPages(1, of: $0, with: $1)[0] }
        for (stack, gate) in zip(stacks, gates) { XCTAssertTrue(registry.gate(for: stack) === gate) }
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction != nil })
        registry.retire()
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testARetiredReplacementReturnsBackOnEveryPage() throws {
        let navigation = makeCobraNavigationController(root: UIViewController())
        let first = makeRegistry(), second = makeRegistry()
        let pages = guardPages(2, of: navigation, with: try XCTUnwrap(first.gate(for: navigation)))
        second.retire()
        first.retire(replacedBy: second, startedBy: pages[1])
        XCTAssertTrue(pages.allSatisfy { $0.navigationItem.backAction == nil })
    }

    func testAGateDoesNotKeepAPageAlive() async throws {
        var (gate, navigation, pages) = guardPages(2)
        weak var lower = pages[0]
        weak var upper = pages[1]
        pages = []
        navigation.setViewControllers([navigation.viewControllers[0]], animated: false)
        // UIKit lets go of a page that left in a later turn of the run loop.
        let deadline = Date().addingTimeInterval(5)
        while autoreleasepool(invoking: { lower != nil || upper != nil }), Date() < deadline {
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTAssertNil(lower)
        XCTAssertNil(upper)
        gate.retire()
    }

    /// Opens pages one above the other and configures one gate for each page while it is on top.
    private func guardPages(_ count: Int) -> (CobraSystemBackGate, UINavigationController, [UIViewController]) {
        let navigation = makeCobraNavigationController(root: UIViewController())
        let gate = makeGate(navigation)
        return (gate, navigation, guardPages(count, of: navigation, with: gate))
    }

    private func guardPages(
        _ count: Int, of navigation: UINavigationController, with gate: CobraSystemBackGate
    ) -> [UIViewController] {
        (1...count).map { id in
            let page = UIViewController()
            navigation.pushViewController(page, animated: false)
            configure(gate, for: page, id: id)
            return page
        }
    }

    private func configure(_ gate: CobraSystemBackGate, for page: UIViewController, id: Int) {
        gate.configure(route: entry(id), bridgeLifetime: UUID(), navigationOwner: page,
                       requestOuterPop: { _ in true }, systemPopPermit: CobraSystemPopPermit(),
                       onAuthorisedBackButtonPop: {})
    }

    private func makeRegistry() -> CobraSystemBackGateRegistry {
        CobraSystemBackGateRegistry(onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in })
    }

    func testSystemReplacedActionIsReboundOnce() throws {
        let root = UIViewController()
        let owner = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.setViewControllers([root, owner], animated: false)
        let gate = makeGate(navigation)
        let lifetime = UUID()
        let permit = CobraSystemPopPermit()
        var guardedPops = 0
        var foreignPops = 0
        func configure() {
            gate.configure(route: entry(), bridgeLifetime: lifetime, navigationOwner: owner,
                           requestOuterPop: { _ in true }, systemPopPermit: permit,
                           onAuthorisedBackButtonPop: { guardedPops += 1 })
        }
        configure()
        owner.navigationItem.backAction = UIAction { _ in foreignPops += 1 }
        let foreign = try XCTUnwrap(owner.navigationItem.backAction)
        configure()
        let restored = try XCTUnwrap(owner.navigationItem.backAction)
        XCTAssertFalse(restored === foreign)
        UIButton(type: .system, primaryAction: restored).sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(guardedPops, 1)
        XCTAssertEqual(foreignPops, 0)
        configure()
        XCTAssertTrue(owner.navigationItem.backAction === restored)
    }

    func testPermitRequiresTheExactEntryAndCurrentToken() {
        let permit = CobraSystemPopPermit()
        let current = entry()
        var consumed: [Int] = []
        let previous = permit.issue(for: current) { _, token in consumed.append(token) }
        let replacement = permit.issue(for: current) { route, token in
            XCTAssertEqual(route, current)
            consumed.append(token)
        }
        permit.revoke(route: current, token: previous)
        XCTAssertFalse(permit.consume(for: entry(context: "retired")))
        XCTAssertFalse(permit.consume(for: entry(mount: "replacement")))
        XCTAssertTrue(permit.consume(for: current))
        XCTAssertFalse(permit.consume(for: current))
        XCTAssertEqual(consumed, [replacement])
        let revoked = permit.issue(for: current) { _, token in consumed.append(token) }
        permit.revoke(route: current, token: revoked)
        XCTAssertFalse(permit.consume(for: current))
        XCTAssertEqual(consumed, [replacement])
        permit.issueVeto(for: current)
        XCTAssertFalse(permit.consumeVeto(for: entry(2)))
        XCTAssertTrue(permit.consumeVeto(for: current))
        XCTAssertFalse(permit.consumeVeto(for: current))
    }

    func testQueuedDeferralCannotReleaseAReplacementOrCancelledEntry() {
        let first = entry()
        let second = entry(mount: "replacement")
        var scheduled: [() -> Void] = []
        var released: [(AnyHashable, String)] = []
        var cancelled: [(AnyHashable, String)] = []
        let response = CobraDeferredExitResponse(
            schedule: { scheduled.append($0) },
            onRelease: { released.append(($0, $1)) },
            onCancel: { cancelled.append(($0, $1)) }
        )
        response.deferResponse(route: first, token: "reused")
        response.releaseWhenGestureSettles()
        response.deferResponse(route: second, token: "reused")
        response.releaseWhenGestureSettles()
        XCTAssertEqual(scheduled.count, 2)
        XCTAssertEqual(cancelled.map { $0.0 }, [first])
        scheduled[0]()
        XCTAssertTrue(released.isEmpty)
        scheduled[1]()
        XCTAssertEqual(released.map { $0.0 }, [second])
        XCTAssertEqual(released.map { $0.1 }, ["reused"])
        scheduled[1]()
        XCTAssertEqual(released.count, 1)

        response.deferResponse(route: first, token: "cancelled")
        response.releaseWhenGestureSettles()
        response.cancel()
        scheduled[2]()
        XCTAssertEqual(cancelled.map { $0.0 }, [first, first])
        XCTAssertEqual(cancelled.map { $0.1 }, ["reused", "cancelled"])
        XCTAssertEqual(released.count, 1)
    }
    func testReplacementCancellationCannotOverwriteANewerReentrantDeferredResponse() {
        var scheduled: [() -> Void] = []
        var released: [AnyHashable] = []
        var cancelled: [AnyHashable] = []
        let first = entry(1)
        let second = entry(2)
        let newest = entry(3)
        weak var current: CobraDeferredExitResponse?
        let response = CobraDeferredExitResponse(
            schedule: { scheduled.append($0) },
            onRelease: { route, _ in released.append(route) },
            onCancel: { route, _ in
                cancelled.append(route)
                if route == first {
                    current?.deferResponse(route: newest, token: "shared-edge-token")
                    current?.releaseWhenGestureSettles()
                }
            }
        )
        current = response
        response.deferResponse(route: first, token: "shared-edge-token")
        response.releaseWhenGestureSettles()
        response.deferResponse(route: second, token: "shared-edge-token")
        for callback in scheduled { callback() }
        XCTAssertEqual(cancelled, [first, second], "the newer nested reservation supersedes the second entry")
        XCTAssertEqual(released, [newest], "cancelling an obsolete response cannot overwrite the newest route/token")
        response.cancel()
        XCTAssertEqual(cancelled.count, 2)
    }

    func testExitApprovalCannotPopAnEntryReconfiguredFromInsideThePolicyCallback() throws {
        let root = UIViewController()
        let owner = UIViewController()
        let navigation = makeCobraNavigationController(root: root)
        navigation.setViewControllers([root, owner], animated: false)
        let gate = makeGate(navigation)
        defer { gate.retire() }
        let permit = CobraSystemPopPermit()
        let original = entry()
        let replacement = entry(2, context: "replacement")
        let originalLifetime = UUID()
        let replacementLifetime = UUID()
        var obsoletePops = 0
        var replacementRequests = 0
        var replacementPops = 0
        gate.configure(route: original, bridgeLifetime: originalLifetime, navigationOwner: owner,
            requestOuterPop: { _ in
                gate.configure(route: replacement, bridgeLifetime: replacementLifetime, navigationOwner: owner,
                    requestOuterPop: { _ in replacementRequests += 1; return true }, systemPopPermit: permit,
                    onAuthorisedBackButtonPop: {
                        replacementPops += 1
                        navigation.popViewController(animated: false)
                    })
                return true
            }, systemPopPermit: permit, onAuthorisedBackButtonPop: {
                obsoletePops += 1
                navigation.popViewController(animated: false)
            })
        let obsolete = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        obsolete.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(obsoletePops, 0)
        XCTAssertEqual(replacementRequests, 0)
        XCTAssertEqual(replacementPops, 0, "approval for the old entry cannot invoke the replacement entry's pop")
        XCTAssertTrue(navigation.topViewController === owner)
        guard navigation.topViewController === owner else { return }
        let current = UIButton(type: .system, primaryAction: try XCTUnwrap(owner.navigationItem.backAction))
        current.sendActions(for: .primaryActionTriggered)
        XCTAssertEqual(replacementRequests, 1)
        XCTAssertEqual(replacementPops, 1)
        XCTAssertTrue(navigation.topViewController === root)
    }

}

/// An app's page that compares equal to every other one of its kind.
private final class EqualPage: UIViewController {
    override func isEqual(_ object: Any?) -> Bool { object is EqualPage }
    override var hash: Int { 1 }
}

private final class EqualStack: UINavigationController {
    override func isEqual(_ object: Any?) -> Bool { object is EqualStack }
    override var hash: Int { 1 }
}

/// Two pages with real bridges that refuse Back and record the page they were asked for.
@MainActor
private final class BridgedStack {
    let navigation = makeCobraNavigationController(root: UIViewController())
    let pages = [ObservedPage(), ObservedPage()]
    private(set) var asked: [Int] = []
    private var bridges: [CobraSystemBackBridgeController] = []

    init(registry: CobraSystemBackGateRegistry) {
        for (index, page) in pages.enumerated() {
            let bridge = CobraSystemBackBridgeController(registry: registry)
            bridges.append(bridge)
            page.addChild(bridge)
            page.view.addSubview(bridge.view)
            bridge.didMove(toParent: page)
            navigation.pushViewController(page, animated: false)
            configure(index, with: registry)
        }
    }

    func configure(_ index: Int, with registry: CobraSystemBackGateRegistry) {
        bridges[index].configure(registry: registry, route: AnyHashable(index),
                                 requestOuterPop: { [weak self] _ in self?.asked.append(index); return false },
                                 systemPopPermit: CobraSystemPopPermit(), onAuthorisedBackButtonPop: {})
    }
}

private final class ObservedPage: UIViewController {
    let item = ObservedItem(title: "")
    override var navigationItem: UINavigationItem { item }
}

private final class ObservedItem: UINavigationItem {
    var onBackAction: ((UIAction?) -> Void)?
    override var backAction: UIAction? {
        didSet { onBackAction?(backAction) }
    }
}
