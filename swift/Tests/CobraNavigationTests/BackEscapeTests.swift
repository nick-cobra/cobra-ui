@testable import CobraNavigation
import UIKit
import XCTest

/// The sample's `BackEscapeTests` perform the gesture with VoiceOver on. These cover the bar the answer is put on.
@MainActor
final class BackEscapeTests: XCTestCase {
    private let owner = UIViewController()
    private lazy var navigation = makeCobraNavigationController(root: UIViewController())
    private lazy var gate = makeGate()
    private let lifetime = UUID()
    private var asked = 0

    func testOnlyTheGuardedScreenIsAsked() {
        guardOwner()
        XCTAssertTrue(escape())
        XCTAssertEqual(asked, 1)

        var ownBack = 0
        let above = UIViewController()
        above.navigationItem.backAction = UIAction { _ in ownBack += 1 }
        navigation.pushViewController(above, animated: false)
        escape()
        XCTAssertEqual([asked, ownBack], [1, 0], "A screen without a bridge keeps UIKit's answer")
    }

    func testARetiredGateIsNotAsked() {
        guardOwner()
        gate.retire()
        escape()
        XCTAssertEqual(asked, 0)
    }

    func testOneBarIsPreparedOnce() {
        guardOwner()
        let barClass: AnyClass? = object_getClass(navigation.navigationBar)
        guardOwner()
        XCTAssertTrue(object_getClass(navigation.navigationBar) === barClass)
        XCTAssertTrue(escape())
        XCTAssertEqual(asked, 1)
    }

    func testABarThatIsObservedBeforeOrAfterIsAsked() {
        let bar = navigation.navigationBar
        var changes = 0
        let before = bar.observe(\.isHidden) { _, _ in changes += 1 }
        guardOwner()
        let after = bar.observe(\.alpha) { _, _ in changes += 1 }
        bar.isHidden.toggle()
        bar.alpha = 0.5
        XCTAssertEqual(changes, 2)
        XCTAssertTrue(escape())
        before.invalidate()
        after.invalidate()
        guardOwner()
        XCTAssertTrue(escape())
        XCTAssertEqual(asked, 2)

        let later = bar.observe(\.alpha) { _, _ in changes += 1 }
        bar.alpha = 1
        XCTAssertEqual(changes, 3)
        XCTAssertTrue(escape())
        later.invalidate()
        XCTAssertTrue(escape())
        XCTAssertEqual(asked, 4)
    }

    func testABarStaysAskedAfterTheAppStopsObservingIt() {
        for _ in 1...2 { // The class that key-value observing makes is the same for both bars.
            navigation = makeCobraNavigationController(root: UIViewController())
            gate = makeGate()
            asked = 0
            let observation = navigation.navigationBar.observe(\.alpha) { _, _ in }
            guardOwner()
            observation.invalidate()
            XCTAssertTrue(escape())
            XCTAssertEqual(asked, 1)
        }
    }

    func testAnObservedBarIsReleased() {
        weak var bar: UINavigationBar?
        autoreleasepool {
            let observation = navigation.navigationBar.observe(\.alpha) { _, _ in }
            guardOwner()
            observation.invalidate()
            bar = navigation.navigationBar
            gate.retire()
            navigation = UINavigationController()
            gate = makeGate()
        }
        XCTAssertNil(bar)
    }

    func testAGuardedRootKeepsUIKitsAnswer() {
        navigation = UINavigationController(rootViewController: owner)
        guardOwner()
        XCTAssertNil(owner.navigationItem.backAction, "UIKit would draw a Back button for it")
        XCTAssertFalse(escape(), "A root has no Back, so the gesture goes on to close a sheet")
        XCTAssertEqual(asked, 0)
    }

    func testABarOfTheAppsOwnClassIsAskedAndKeepsItsBehaviour() {
        navigation = UINavigationController(navigationBarClass: OwnBar.self, toolbarClass: nil)
        navigation.viewControllers = [UIViewController()]
        guardOwner()
        XCTAssertTrue(escape())
        XCTAssertEqual(asked, 1)
        gate.retire()
        XCTAssertTrue(escape(), "The app's own answer")
        XCTAssertEqual((navigation.navigationBar as? OwnBar)?.escapes, 1)
    }

    @discardableResult
    private func escape() -> Bool { navigation.navigationBar.accessibilityPerformEscape() }

    private func makeGate() -> CobraSystemBackGate {
        CobraSystemBackGate(
            navigationController: navigation,
            onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
        )
    }

    private func guardOwner() {
        navigation.loadViewIfNeeded()
        if navigation.topViewController !== owner { navigation.pushViewController(owner, animated: false) }
        gate.configure(route: AnyHashable("form"), bridgeLifetime: lifetime, navigationOwner: owner,
                       requestOuterPop: { [unowned self] _ in asked += 1; return false },
                       systemPopPermit: CobraSystemPopPermit(), onAuthorisedBackButtonPop: {})
    }
}

private final class OwnBar: UINavigationBar {
    private(set) var escapes = 0

    override func accessibilityPerformEscape() -> Bool {
        escapes += 1
        return true
    }
}
