@testable import CobraNavigation
import ObjectiveC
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

    func testASecondCopyRecognisesAGuardedActionThroughTheFirstCopysSubclass() throws {
        let guardedKey = unsafeBitCast(NSSelectorFromString("cobraBackEscapeGuarded"), to: UnsafeRawPointer.self)
        let observationKey = unsafeBitCast(NSSelectorFromString("cobraBackEscapeObservation"), to: UnsafeRawPointer.self)

        // Direction A: another copy registered the bar subclass; this copy registers the guarded action.
        let sharedNav = UINavigationController(navigationBarClass: SharedSubclassBar.self, toolbarClass: nil)
        let root = UIViewController()
        let guardedPage = UIViewController()
        sharedNav.viewControllers = [root, guardedPage]
        sharedNav.loadViewIfNeeded()
        let sharedBar = sharedNav.navigationBar
        let subclassName = "CobraBackEscape_" + NSStringFromClass(SharedSubclassBar.self)
        let escapeSelector = #selector(NSObject.accessibilityPerformEscape)
        let markerSelector = NSSelectorFromString("cobraBackEscape")
        if let existingSubclass = objc_lookUpClass(subclassName) {
            object_setClass(sharedBar, existingSubclass)
        } else if let subclass = objc_allocateClassPair(SharedSubclassBar.self, subclassName, 0),
                  let method = class_getInstanceMethod(UINavigationBar.self, escapeSelector) {
            let answer: @convention(block) (UINavigationBar) -> Bool = { bar in
                if bar.backItem != nil, let item = bar.topItem, item.searchController?.isActive != true,
                   let action = item.backAction,
                   (objc_getAssociatedObject(action, guardedKey) as? Bool) == true {
                    UIControl().sendAction(action)
                    return true
                }
                typealias Answer = @convention(c) (UINavigationBar, Selector) -> Bool
                return unsafeBitCast(
                    class_getMethodImplementation(SharedSubclassBar.self, escapeSelector), to: Answer.self
                )(bar, escapeSelector)
            }
            let implementation = imp_implementationWithBlock(answer)
            class_addMethod(subclass, escapeSelector, implementation, method_getTypeEncoding(method))
            class_addMethod(subclass, markerSelector, implementation, method_getTypeEncoding(method))
            objc_registerClassPair(subclass)
            object_setClass(sharedBar, subclass)
        } else {
            XCTFail("Failed to prepare pre-registered subclass \(subclassName)")
            return
        }

        var ran = 0
        guardedPage.navigationItem.backAction = UIAction { _ in ran += 1 }
        let guardedAction = try XCTUnwrap(guardedPage.navigationItem.backAction)
        CobraBackEscape.run(guardedAction, for: sharedBar)
        XCTAssertTrue(sharedBar.accessibilityPerformEscape())
        XCTAssertEqual(ran, 1)
        XCTAssertEqual((sharedBar as? SharedSubclassBar)?.escapes, 0)

        var ownRan = 0
        let unguardedPage = UIViewController()
        unguardedPage.navigationItem.backAction = UIAction { _ in ownRan += 1 }
        sharedNav.pushViewController(unguardedPage, animated: false)
        XCTAssertFalse(sharedBar.accessibilityPerformEscape())
        XCTAssertEqual(ownRan, 0)
        XCTAssertEqual((sharedBar as? SharedSubclassBar)?.escapes, 1)

        // Direction B: this copy registered the bar subclass; another copy marked the guarded action.
        guardOwner()
        var otherRan = 0
        let otherPage = UIViewController()
        otherPage.navigationItem.backAction = UIAction { _ in otherRan += 1 }
        let otherCopyAction = try XCTUnwrap(otherPage.navigationItem.backAction)
        objc_setAssociatedObject(otherCopyAction, guardedKey, NSNumber(value: true), .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
        navigation.pushViewController(otherPage, animated: false)
        XCTAssertTrue(escape())
        XCTAssertEqual(otherRan, 1)

        var secondOwnRan = 0
        let secondUnguarded = UIViewController()
        secondUnguarded.navigationItem.backAction = UIAction { _ in secondOwnRan += 1 }
        navigation.pushViewController(secondUnguarded, animated: false)
        escape()
        XCTAssertEqual([otherRan, secondOwnRan], [1, 0])

        // KVO keep-alive observation uses the shared selector key.
        let observedNav1 = makeCobraNavigationController(root: UIViewController())
        observedNav1.loadViewIfNeeded()
        let obs1 = observedNav1.navigationBar.observe(\.alpha) { _, _ in }
        let existingObservation = NSObject()
        objc_setAssociatedObject(
            observedNav1.navigationBar, observationKey, existingObservation, .OBJC_ASSOCIATION_RETAIN_NONATOMIC
        )
        CobraBackEscape.run(UIAction { _ in }, for: observedNav1.navigationBar)
        XCTAssertTrue(
            objc_getAssociatedObject(observedNav1.navigationBar, observationKey) as AnyObject? === existingObservation
        )
        obs1.invalidate()

        let observedNav2 = makeCobraNavigationController(root: UIViewController())
        observedNav2.loadViewIfNeeded()
        let obs2 = observedNav2.navigationBar.observe(\.alpha) { _, _ in }
        CobraBackEscape.run(UIAction { _ in }, for: observedNav2.navigationBar)
        XCTAssertNotNil(objc_getAssociatedObject(observedNav2.navigationBar, observationKey))
        obs2.invalidate()
    }

    func testRemoveActionRecognisesAGuardedActionMarkedByAnotherCopy() throws {
        let guardedKey = unsafeBitCast(NSSelectorFromString("cobraBackEscapeGuarded"), to: UnsafeRawPointer.self)

        let guardedPage = UIViewController()
        guardedPage.navigationItem.backAction = UIAction { _ in }
        let otherCopyAction = try XCTUnwrap(guardedPage.navigationItem.backAction)
        objc_setAssociatedObject(otherCopyAction, guardedKey, NSNumber(value: true), .OBJC_ASSOCIATION_RETAIN_NONATOMIC)

        let unguardedPage = UIViewController()
        unguardedPage.navigationItem.backAction = UIAction { _ in }
        let ownAction = try XCTUnwrap(unguardedPage.navigationItem.backAction)

        CobraBackEscape.removeAction(from: guardedPage)
        CobraBackEscape.removeAction(from: unguardedPage)

        XCTAssertNil(guardedPage.navigationItem.backAction)
        XCTAssertTrue(unguardedPage.navigationItem.backAction === ownAction)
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

private final class SharedSubclassBar: UINavigationBar {
    private(set) var escapes = 0

    override func accessibilityPerformEscape() -> Bool {
        escapes += 1
        return false
    }
}
