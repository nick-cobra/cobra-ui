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
        owner.navigationItem.rightBarButtonItem = UIBarButtonItem(
            title: "More", primaryAction: UIAction { _ in }, menu: UIMenu(children: [UIAction(title: "Copy") { _ in }]))
        let gate = try await mountGate()
        let all = buttonsWithMenu()
        XCTAssertEqual(all.count, 2, "Back and the app's own button")

        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
        // UIKit turns the menu on again when it redraws the button.
        all.forEach { $0.isContextMenuInteractionEnabled = true }
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
        let app = try XCTUnwrap(buttonsWithMenu().first)
        XCTAssertTrue(app.allTargets.isDisjoint(with: try XCTUnwrap(all.first { $0 !== app }).allTargets))
        XCTAssertTrue(below.navigationItem.backBarButtonItem === ownItem)

        gate.retire()
        XCTAssertEqual(buttonsWithMenu().count, 2)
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

    func testAScreenAboveTheGuardedOneKeepsItsList() async throws {
        let gate = try await mountGate()
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 0)
        let above = UIViewController()
        above.navigationItem.backAction = UIAction { _ in }
        navigation.pushViewController(above, animated: false)
        try await until { self.buttonsWithMenu().count == 1 }
        touch()
        XCTAssertEqual(buttonsWithMenu().count, 1)
        gate.retire()
    }

    func testOnlyAListThatWasOnIsGivenBack() {
        let bar = UINavigationBar(), target = UIView()
        let withList = UIButton(type: .system), withoutList = UIButton(type: .system)
        for button in [withList, withoutList] {
            button.addTarget(target, action: #selector(UIView.layoutSubviews), for: .touchUpInside)
            target.addSubview(button)
        }
        bar.addSubview(target)
        withList.isContextMenuInteractionEnabled = true
        withoutList.isContextMenuInteractionEnabled = false
        let list = CobraBackHistoryList()
        list.keepOff(in: bar) { true }
        for recogniser in bar.gestureRecognizers ?? [] where recogniser.delegate === list {
            XCTAssertFalse(list.gestureRecognizer(recogniser, shouldReceive: UITouch()))
        }
        XCTAssertFalse(withList.isContextMenuInteractionEnabled)
        list.stop()
        XCTAssertTrue(withList.isContextMenuInteractionEnabled)
        XCTAssertFalse(withoutList.isContextMenuInteractionEnabled)
        XCTAssertFalse((bar.gestureRecognizers ?? []).contains { $0.delegate === list })
    }

    func testAButtonInTheAppsOwnViewOnTheBarKeepsItsMenu() async throws {
        let gate = try await mountGate()
        let header = Header(frame: CGRect(x: 100, y: 0, width: 80, height: 40))
        let button = UIButton(type: .system)
        button.addTarget(header, action: #selector(Header.pressed), for: .touchUpInside)
        button.menu = UIMenu(children: [UIAction(title: "Copy") { _ in }])
        header.addSubview(button)
        navigation.navigationBar.addSubview(header)
        XCTAssertEqual(buttonsWithMenu().count, 2)
        touch()
        XCTAssertEqual(buttonsWithMenu(), [button])
        gate.retire()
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

private final class Header: UIView {
    @objc func pressed() {}
}
