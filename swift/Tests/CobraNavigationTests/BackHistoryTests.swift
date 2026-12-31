@testable import CobraNavigation
import SwiftUI
import UIKit
import XCTest

/// UIKit opens its list of earlier screens from the context menu of the Back button.
@MainActor
final class BackHistoryTests: XCTestCase {
    private let below = UIViewController()
    private let owner = UIViewController()
    private lazy var navigation = makeCobraNavigationController(root: UIViewController())
    private let window = UIWindow(frame: UIScreen.main.bounds)
    private let lifetime = UUID()

    override func tearDown() async throws {
        window.isHidden = true
        window.rootViewController = nil
    }

    func testAGateTurnsOnlyTheBackListOffAtEachTouchAndRetiringReturnsIt() async throws {
        let ownItem = UIBarButtonItem(title: "Mine", style: .plain, target: nil, action: nil)
        below.navigationItem.backBarButtonItem = ownItem
        // UIKit wires an item differently for a tap that opens its menu, runs an action or calls a target.
        let menu = UIMenu(children: [UIAction(title: "Copy") { _ in }])
        let onTarget = UIBarButtonItem(title: "C", style: .plain, target: self, action: #selector(pressed))
        onTarget.menu = menu
        owner.navigationItem.leftItemsSupplementBackButton = true
        owner.navigationItem.leftBarButtonItem = UIBarButtonItem(title: "A", menu: menu)
        owner.navigationItem.rightBarButtonItems = [
            UIBarButtonItem(title: "B", primaryAction: UIAction { _ in }, menu: menu), onTarget,
        ]
        let gate = try await mountGate()
        let all = buttonsWithMenu()
        XCTAssertEqual(all.count, 4, "Back and the app's own three buttons")

        touch()
        let apps = buttonsWithMenu()
        XCTAssertEqual(apps.count, 3)
        // UIKit turns the menu on again when it redraws the button.
        all.forEach { $0.isContextMenuInteractionEnabled = true }
        touch()
        XCTAssertEqual(Set(buttonsWithMenu()), Set(apps))
        let back = try XCTUnwrap(all.first { !apps.contains($0) })
        XCTAssertTrue(apps.allSatisfy { $0.allTargets.isDisjoint(with: back.allTargets) })
        XCTAssertTrue(below.navigationItem.backBarButtonItem === ownItem)

        gate.retire()
        XCTAssertEqual(buttonsWithMenu().count, 4)
        XCTAssertTrue(below.navigationItem.backBarButtonItem === ownItem)
    }

    func testRemovingTheBridgeReturnsTheListAndUIKitsOwnBack() async throws {
        let ownItem = UIBarButtonItem(title: "Own", style: .plain, target: nil, action: nil)
        below.navigationItem.backBarButtonItem = ownItem
        let gate = try await mountGate()
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 0)
        gate.invalidate(route: AnyHashable("form"), bridgeLifetime: lifetime, navigationOwner: owner)
        XCTAssertEqual(buttonsWithMenu().count, 1)
        XCTAssertNil(owner.navigationItem.backAction, "A removed bridge must not leave a Back button that does nothing")
        XCTAssertTrue(below.navigationItem.backBarButtonItem === ownItem)
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
    }

    func testScreensAboveAGuardedOneOpenNoListUntilItsBridgeIsGone() async throws {
        for retires in [true, false] {
            let gate = try await mountGate()
            for _ in 1...2 {
                try await push(UIViewController())
                touch()
                XCTAssertEqual(buttonsWithMenu().count, 0)
            }
            if retires {
                gate.retire()
            } else {
                gate.invalidate(route: AnyHashable("form"), bridgeLifetime: lifetime, navigationOwner: owner)
            }
            XCTAssertEqual(buttonsWithMenu().count, 1)
            touch()
            XCTAssertEqual(buttonsWithMenu().count, 1)
        }
    }

    func testAScreenBelowTheGuardedOneKeepsItsListAfterTheGuardedOneLeft() async throws {
        let gate = try await mountGate()
        try await push(UIViewController())
        touch()
        navigation.popToViewController(below, animated: false)
        try await until { self.buttonsWithMenu().count == 1 }
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
        gate.retire()
    }

    /// Both screens use one gate, which knows only the bridge of the top one.
    func testRemovingTheUpperBridgeKeepsTheListOffAboveAGuardedScreen() async throws {
        let gate = try await mountGate()
        let above = UIViewController(), lifetimeAbove = UUID()
        try await push(above)
        gate.configure(route: AnyHashable("above"), bridgeLifetime: lifetimeAbove, navigationOwner: above,
                       requestOuterPop: { _ in false }, systemPopPermit: CobraSystemPopPermit(),
                       onAuthorisedBackButtonPop: {})
        touch()
        gate.invalidate(route: AnyHashable("above"), bridgeLifetime: lifetimeAbove, navigationOwner: above)
        XCTAssertNil(above.navigationItem.backAction)
        try await Task.sleep(nanoseconds: 100_000_000) // UIKit draws its own button.
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 0)
        gate.retire()
        XCTAssertEqual(buttonsWithMenu().count, 1)
    }

    func testTheChildBridgeKeepsTheListOffAboveItsScreenUntilItIsDismantled() async throws {
        let bridge = CobraChildSystemBackBridge(requestOuterPop: { false }, onAuthorisedBack: {})
        let owner = UIHostingController(rootView: Color.clear.background { bridge })
        try await mount(owner)
        try await until { owner.navigationItem.backAction != nil }
        let controller = try XCTUnwrap(owner.children.first)
        for _ in 1...2 {
            try await push(UIViewController())
            touch()
            XCTAssertEqual(buttonsWithMenu().count, 0)
        }
        CobraChildSystemBackBridge.dismantleUIViewController(controller, coordinator: ())
        XCTAssertEqual(buttonsWithMenu().count, 1)
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
    }

    func testAScreenBelowTheOneWithAChildBridgeKeepsItsListAfterThatOneLeft() async throws {
        let bridge = CobraChildSystemBackBridge(requestOuterPop: { false }, onAuthorisedBack: {})
        let owner = UIHostingController(rootView: Color.clear.background { bridge })
        try await mount(owner)
        try await until { owner.navigationItem.backAction != nil }
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 0)
        navigation.popToViewController(below, animated: false)
        try await until { self.buttonsWithMenu().count == 1 }
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
        XCTAssertNotNil(owner.navigationItem.backAction, "The app keeps the screen, and its bridge is live")
    }

    func testAScreenThatComparesEqualToTheGuardedOneThatLeftHasItsList() async throws {
        let bridge = CobraChildSystemBackBridge(requestOuterPop: { false }, onAuthorisedBack: {})
        let guarded = EqualPage(rootView: AnyView(Color.clear.background { bridge }))
        try await mount(guarded)
        try await until { guarded.navigationItem.backAction != nil }
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 0)
        navigation.popToViewController(below, animated: false)
        let other = EqualPage(rootView: AnyView(Color.clear))
        XCTAssertEqual(other, guarded)
        try await push(other)
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
        XCTAssertNotNil(guarded.navigationItem.backAction, "The app keeps the screen, and its bridge is live")
    }

    func testOnlyAListThatWasOnIsGivenBack() async throws {
        owner.navigationItem.backAction = UIAction { _ in }
        try await mount(owner)
        let back = try XCTUnwrap(buttonsWithMenu().first)
        let list = CobraBackHistoryList()
        for hadList in [true, false] {
            back.isContextMenuInteractionEnabled = hadList
            list.keepOff(in: navigation.navigationBar) { true }
            touch()
            XCTAssertFalse(back.isContextMenuInteractionEnabled)
            list.stop()
            XCTAssertEqual(back.isContextMenuInteractionEnabled, hadList)
            XCTAssertFalse((navigation.navigationBar.gestureRecognizers ?? []).contains { $0.delegate === list })
        }
    }

    func testControlsInTheAppsOwnViewsOnTheBarKeepTheirMenus() async throws {
        let gate = try await mountGate()
        // One view of the app's own class and a plain one. Both report to a view directly inside the bar, as Back does.
        let views = [Header(), UIView()]
        var apps: Set<UIControl> = []
        for view in views {
            for control in [UIButton(type: .system), OwnButton()] {
                control.addTarget(view, action: #selector(UIView.setNeedsLayout), for: .primaryActionTriggered)
                control.isContextMenuInteractionEnabled = true
                view.addSubview(control)
                apps.insert(control)
            }
            navigation.navigationBar.addSubview(view)
        }
        XCTAssertEqual(buttonsWithMenu().count, apps.count + 1, "Back has its list as well")
        touch()
        XCTAssertEqual(Set(buttonsWithMenu()), apps)
        gate.retire()
    }

    func testAnActionTheAppSetBeforeTheBridgeIsReplacedAndDoesNotComeBack() async throws {
        let own = UIAction(identifier: UIAction.Identifier("own")) { _ in }
        for retires in [true, false] {
            owner.navigationItem.backAction = own
            let gate = try await mountGate()
            XCTAssertNotNil(owner.navigationItem.backAction)
            XCTAssertNotEqual(owner.navigationItem.backAction?.identifier, own.identifier)
            if retires {
                gate.retire()
            } else {
                gate.invalidate(route: AnyHashable("form"), bridgeLifetime: lifetime, navigationOwner: owner)
            }
            XCTAssertNil(owner.navigationItem.backAction)
        }

        let bridge = CobraChildSystemBackBridge(requestOuterPop: { false }, onAuthorisedBack: {})
        let hosting = UIHostingController(rootView: Color.clear.background { bridge })
        hosting.navigationItem.backAction = own
        try await mount(hosting)
        try await until { hosting.navigationItem.backAction.map { $0.identifier != own.identifier } == true }
        let controller = try XCTUnwrap(hosting.children.first)
        CobraChildSystemBackBridge.dismantleUIViewController(controller, coordinator: ())
        XCTAssertNil(hosting.navigationItem.backAction)
    }

    func testTheChildBridgeTurnsTheListOffAndReturnsItWhenDismantled() async throws {
        let bridge = CobraChildSystemBackBridge(requestOuterPop: { false }, onAuthorisedBack: {})
        let owner = UIHostingController(rootView: Color.clear.background { bridge })
        let ownItem = UIBarButtonItem(title: "Own", style: .plain, target: nil, action: nil)
        below.navigationItem.backBarButtonItem = ownItem
        try await mount(owner)
        try await until { owner.navigationItem.backAction != nil }
        let controller = try XCTUnwrap(owner.children.first)
        XCTAssertEqual(buttonsWithMenu().count, 1)
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 0)
        CobraChildSystemBackBridge.dismantleUIViewController(controller, coordinator: ())
        XCTAssertEqual(buttonsWithMenu().count, 1)
        XCTAssertTrue(below.navigationItem.backBarButtonItem === ownItem)
    }

    @objc private func pressed() {}

    private func mountGate() async throws -> CobraSystemBackGate {
        try await mount(owner)
        let gate = CobraSystemBackGate(
            navigationController: navigation,
            onReleaseDeferredResponse: { _, _ in }, onCancelDeferredResponse: { _, _ in }
        )
        gate.configure(route: AnyHashable("form"), bridgeLifetime: lifetime, navigationOwner: owner,
                       requestOuterPop: { _ in false }, systemPopPermit: CobraSystemPopPermit(),
                       onAuthorisedBackButtonPop: {})
        try await Task.sleep(nanoseconds: 100_000_000)
        return gate
    }

    private func mount(_ top: UIViewController) async throws {
        navigation.setViewControllers([navigation.viewControllers[0], below, top], animated: false)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        try await until { !self.buttonsWithMenu().isEmpty }
    }

    private func push(_ page: UIViewController) async throws {
        navigation.pushViewController(page, animated: false)
        try await until { self.buttonsWithMenu().count == 1 }
    }

    /// UIKit asks the delegate of a recogniser about each touch as the touch starts.
    private func touch() {
        for view in [navigation.view!, navigation.navigationBar] {
            for recogniser in view.gestureRecognizers ?? [] {
                guard let delegate = recogniser.delegate,
                      Bundle(for: type(of: delegate)) != Bundle(for: UIView.self) else { continue }
                _ = delegate.gestureRecognizer?(recogniser, shouldReceive: UITouch())
            }
        }
    }

    private func buttonsWithMenu() -> [UIControl] {
        navigation.navigationBar.layoutIfNeeded()
        var pending: [UIView] = [navigation.navigationBar]
        var found: [UIControl] = []
        while let view = pending.popLast() {
            pending += view.subviews
            if let button = view as? UIControl, button.isContextMenuInteractionEnabled { found.append(button) }
        }
        return found
    }

    private func until(_ predicate: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(5)
        while !predicate(), Date() < deadline { try await Task.sleep(nanoseconds: 20_000_000) }
        XCTAssertTrue(predicate(), "The mounted navigation bar did not reach the expected state")
    }
}

/// An app's screen that compares equal to every other one of its kind.
private final class EqualPage: UIHostingController<AnyView> {
    override func isEqual(_ object: Any?) -> Bool { object is EqualPage }
    override var hash: Int { 1 }
}

private final class Header: UIView {}

private final class OwnButton: UIButton {}
