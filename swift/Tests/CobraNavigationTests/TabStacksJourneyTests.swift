@testable import CobraNavigation
import SwiftUI
import UIKit
import XCTest

@MainActor
final class TabStacksJourneyTests: XCTestCase {
    private let model = TabStacksModel()
    private var window: UIWindow!
    private var animationsWereEnabled = true

    override func setUp() async throws {
        // Before iOS 27 an animated tab change never finishes in a test process without a window scene (#111).
        animationsWereEnabled = UIView.areAnimationsEnabled
        if #unavailable(iOS 27) { UIView.setAnimationsEnabled(false) }
        window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = UIHostingController(rootView: TabStacksFixture(model: model))
        window.makeKeyAndVisible()
        try await until("the first tab") { self.isShown("home") }
    }

    override func tearDown() async throws {
        window.isHidden = true
        window.rootViewController = nil
        UIView.setAnimationsEnabled(animationsWereEnabled)
    }

    func testAPageOpensAboveTheOneThatAskedAndClosesWithoutAsking() async throws {
        try await open("note", from: "home")
        XCTAssertEqual(titles(above: "home"), ["Page home", "Page note"])
        // The page below is not the visible one, so it moves nothing.
        try stack("home").open("other")
        try stack("home").close()
        XCTAssertNil(model.pages["other"])
        model.mayClose = false
        try stack("note").close()
        try await until("the first page") { self.isShown("home") && self.titles(above: "home").count == 1 }
        XCTAssertEqual(model.asked, 0)
        try stack("home").close()
        XCTAssertEqual(titles(above: "home"), ["Page home"])
    }

    func testTwoFastTapsOpenOnePage() async throws {
        try stack("home").open("note")
        try stack("home").open("other")
        try await until("the opened page") { self.isShown("note") }
        XCTAssertNil(model.pages["other"])
        XCTAssertEqual(titles(above: "home"), ["Page home", "Page note"])
    }

    func testBackAsksOnceAndLeavesOnlyWhenThePageMayClose() async throws {
        try await open("note", from: "home")
        model.mayClose = false
        try pressBack(on: "note")
        try await pause()
        XCTAssertEqual(model.asked, 1)
        XCTAssertTrue(isShown("note"))
        model.mayClose = true
        try pressBack(on: "note")
        try await until("the first page") { self.isShown("home") }
        XCTAssertEqual(model.asked, 1)
    }

    func testThePagesStayWhileAnotherTabIsShownAndTheOuterViewIsDrawnAgain() async throws {
        try await open("note", from: "home")
        let home = try pages(of: "home")
        try await select(1, shows: "settings")
        try await open("language", from: "settings")
        let settings = try pages(of: "settings")
        for revision in 1...2 {
            model.revision = revision
            try await until("the drawing") { self.model.drawn == revision }
            try await select(0, shows: "note")
            XCTAssertEqual(try pages(of: "home"), home)
            try await select(1, shows: "language")
            XCTAssertEqual(try pages(of: "settings"), settings)
        }
        XCTAssertEqual(model.made, ["home", "note", "settings", "language"])
        // A page that opens now comes from the latest drawing.
        try await open("other", from: "language")
        XCTAssertEqual(model.revisions, ["home": 0, "note": 0, "settings": 0, "language": 0, "other": 2])
    }

    func testAPageClosesWhenItsSaveEndsWhileAnotherTabIsShown() async throws {
        try await open("note", from: "home")
        try await select(1, shows: "settings")
        try stack("note").close()
        XCTAssertTrue(isShown("settings"))
        try await select(0, shows: "home")
        XCTAssertEqual(titles(above: "home"), ["Page home"])
        try await open("other", from: "home")
    }

    func testNothingMovesOrAsksAfterTheTabsHaveGone() async throws {
        try await open("note", from: "home")
        let home = try pages(of: "home"), note = try stack("note")
        let stacks = try XCTUnwrap(model.pages["note"]?.navigationController)
        model.mayClose = false
        // Before iOS 26 the swipe starts at the edge, in a recogniser of UIKit's that a test cannot move.
        if #available(iOS 26, *) {
            let swipe = try XCTUnwrap(stacks.view.gestureRecognizers?.first {
                String(describing: type(of: $0)) == "CobraSystemContentPopGate"
            })
            let finger = Finger(stacks.view)
            swipe.touchesBegan([finger], with: UIEvent())
            finger.x = 350
            swipe.touchesMoved([finger], with: UIEvent())
            XCTAssertEqual(model.refused, 1, "the page refused the swipe")
        }
        XCTAssertEqual(model.asked, 0, "the finger is still down")
        model.isShown = false
        try await until("the tabs to go") { self.model.pages["note"]?.viewIfLoaded?.window == nil }
        note.open("other")
        note.close()
        try await pause()
        XCTAssertEqual(stacks.viewControllers, home)
        XCTAssertNil(model.pages["other"])
        XCTAssertEqual(model.asked, 0)
    }

    func testAMoveWhileTheFirstPageIsMadeDoesNothing() {
        var made: [String] = []
        let stack = TabPageStack(tab: "home") { destination, moves in
            made.append(destination)
            moves.open("note")
            moves.close()
            return CobraStackPage(title: destination, controller: UIViewController())
        }
        XCTAssertEqual(made, ["home"])
        XCTAssertEqual(stack.controller.viewControllers.count, 1)
    }

    func testARetiredStackOpensNothing() async throws {
        for retired in [false, true] {
            var made: [String] = []
            var home: CobraTabStacks.Stack?
            let stack = TabPageStack(tab: "home") { destination, moves in
                made.append(destination)
                home = home ?? moves
                return CobraStackPage(title: destination, controller: UIViewController())
            }
            window.rootViewController = stack.controller
            window.layoutIfNeeded()
            if retired { stack.retire() }
            try XCTUnwrap(home).open("note")
            try await pause()
            XCTAssertEqual(made, retired ? ["home"] : ["home", "note"])
            stack.retire()
        }
    }

    func testARefusedSwipeAsksWhenItEndsUnlessTheStackHasGone() throws {
        for (ending, asks) in [(Ending.released, 1), (.takenBack, 0), (.retired, 0)] {
            var asked = 0
            let stack = TabPageStack(tab: "home") { destination, _ in
                CobraStackPage(title: destination, controller: UIViewController(),
                               mayClose: { false }, askToClose: { asked += 1 })
            }
            let root = try XCTUnwrap(stack.visiblePage)
            let page = CobraStackPage(title: "", controller: UIViewController(),
                                      mayClose: { false }, askToClose: { asked += 1 })
            XCTAssertFalse(stack.mayClose(page, at: root, swipe: "swipe"))
            XCTAssertEqual(asked, 0, "the finger is still down")
            if ending == .retired { stack.retire() }
            stack.swipeEnded(AnyHashable(root), token: "swipe", wouldGoBack: ending != .takenBack)
            stack.swipeEnded(AnyHashable(root), token: "swipe", wouldGoBack: true)
            XCTAssertEqual(asked, asks, "\(ending)")
        }
    }

    private enum Ending { case released, takenBack, retired }

    private func stack(_ destination: String) throws -> CobraTabStacks.Stack {
        try XCTUnwrap(model.stacks[destination])
    }

    private func open(_ destination: String, from source: String) async throws {
        try stack(source).open(destination)
        try await until(destination) { self.isShown(destination) }
    }

    private func isShown(_ destination: String) -> Bool {
        guard let page = model.pages[destination], let navigation = page.navigationController else { return false }
        return page.viewIfLoaded?.window === window && page.parent === navigation.topViewController
            && navigation.transitionCoordinator == nil && navigation.view.window === window
    }

    private func pages(of tab: String) throws -> [UIViewController] {
        try XCTUnwrap(model.pages[tab]?.navigationController).viewControllers
    }

    private func titles(above tab: String) -> [String?] {
        (try? pages(of: tab).map(\.title)) ?? []
    }

    private func pressBack(on destination: String) throws {
        let page = try XCTUnwrap(model.pages[destination]?.parent)
        UIControl().sendAction(try XCTUnwrap(page.navigationItem.backAction))
    }

    private func select(_ index: Int, shows destination: String) async throws {
        let tabs = try XCTUnwrap(tabController(in: window.rootViewController))
        tabs.selectedIndex = index
        tabs.delegate?.tabBarController?(tabs, didSelect: try XCTUnwrap(tabs.selectedViewController))
        try await until(destination) { self.isShown(destination) }
    }

    private func tabController(in controller: UIViewController?) -> UITabBarController? {
        guard let controller else { return nil }
        return controller as? UITabBarController ?? controller.children.lazy.compactMap { self.tabController(in: $0) }.first
    }

    private func pause() async throws { try await Task.sleep(nanoseconds: 300_000_000) }

    private func until(_ what: String, _ condition: () -> Bool) async throws {
        for _ in 0..<500 where !condition() { try await Task.sleep(nanoseconds: 10_000_000) }
        XCTAssertTrue(condition(), "Timed out: \(what)")
    }
}

private final class Finger: UITouch {
    var x: CGFloat = 20
    private let touched: UIView
    init(_ touched: UIView) { self.touched = touched }
    override var view: UIView? { touched }
    override func location(in view: UIView?) -> CGPoint { CGPoint(x: x, y: 300) }
}

@MainActor
private final class TabStacksModel: ObservableObject {
    @Published var isShown = true
    @Published var revision = 0
    var mayClose = true
    var refused = 0
    var asked = 0
    var drawn = 0
    var made: [String] = []
    var revisions: [String: Int] = [:]
    var pages: [String: UIViewController] = [:]
    var stacks: [String: CobraTabStacks.Stack] = [:]
}

private struct TabStacksFixture: View {
    @ObservedObject var model: TabStacksModel

    var body: some View {
        if model.isShown {
            let revision = model.revision
            let _ = model.drawn = revision
            CobraTabStacks(tabs: [
                CobraTabDescriptor(id: "home", title: "Home \(model.revision)", systemImage: "house"),
                CobraTabDescriptor(id: "settings", title: "Settings", systemImage: "gearshape")
            ]) { destination, stack in
                let page = UIViewController()
                model.made.append(destination)
                model.revisions[destination] = revision
                model.pages[destination] = page
                model.stacks[destination] = stack
                return CobraStackPage(title: "Page \(destination)", controller: page,
                                      mayClose: {
                                          if !model.mayClose { model.refused += 1 }
                                          return model.mayClose
                                      }, askToClose: { model.asked += 1 })
            }
        }
    }
}
