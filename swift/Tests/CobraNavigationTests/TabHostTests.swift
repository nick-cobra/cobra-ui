import Combine
import SwiftUI
import UIKit
import XCTest
@testable import CobraNavigation

@MainActor
final class TabHostTests: XCTestCase {
    func testLegacyAppearanceUsesCallerTintInEveryNativeLayout() {
        let tint = UIColor(red: 0.2, green: 0.3, blue: 0.7, alpha: 1)
        let appearance = CobraTabBarAppearance.makeLegacy(tint: tint)
        for item in [appearance.stackedLayoutAppearance, appearance.inlineLayoutAppearance,
                     appearance.compactInlineLayoutAppearance] {
            XCTAssertEqual(item.selected.iconColor, tint)
            XCTAssertEqual(item.selected.titleTextAttributes[.foregroundColor] as? UIColor, tint)
        }
        XCTAssertEqual(CobraTabBarRenderingMode.resolve(osMajorVersion: 25), .legacyUnifiedMaterial)
        XCTAssertEqual(CobraTabBarRenderingMode.resolve(osMajorVersion: 26), .floatingLiquidGlass)
    }

    func testSelectionDescriptorAndAppearanceUpdatesRetainControllersAndScrollUntilShellRemoval() async throws {
        // Before iOS 27 an animated tab change never finishes in a test process without a window scene (#111).
        let animationsWereEnabled = UIView.areAnimationsEnabled
        if #unavailable(iOS 27) { UIView.setAnimationsEnabled(false) }
        defer { UIView.setAnimationsEnabled(animationsWereEnabled) }
        let model = TabFixtureModel()
        let host = UIHostingController(rootView: TabFixture(model: model))
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil }

        try await until("first root mounts") { model.controllers["gallery"]?.viewIfLoaded?.window === window }
        let tabs = try XCTUnwrap(tabController(in: host))
        func shows(_ id: String, index: Int) -> Bool {
            guard tabs.selectedIndex == index, let selected = tabs.selectedViewController,
                  let controller = model.controllers[id], controller.viewIfLoaded?.window === window else { return false }
            return controller.view.isDescendant(of: selected.view)
        }
        try await until("first native tab is selected") { shows("gallery", index: 0) }
        let gallery = try XCTUnwrap(model.controllers["gallery"])
        gallery.scroll.setContentOffset(CGPoint(x: 0, y: 240), animated: false)
        model.selection = "tasks"
        try await until("second native tab is selected") { shows("tasks", index: 1) }
        let tasks = try XCTUnwrap(model.controllers["tasks"])
        tasks.scroll.setContentOffset(CGPoint(x: 0, y: 360), animated: false)
        let lifetimes = model.mounts

        for revision in 1...3 {
            model.revision = revision
            model.dark.toggle()
            model.selection = "gallery"
            try await until("retained first root returns") { shows("gallery", index: 0) }
            XCTAssertEqual(gallery.scroll.contentOffset.y, 240, accuracy: 0.5)
            model.selection = "tasks"
            try await until("retained second root returns") { shows("tasks", index: 1) }
            XCTAssertEqual(tasks.scroll.contentOffset.y, 360, accuracy: 0.5)
            XCTAssertEqual(tabs.tabBar.items?.map(\.title), ["Gallery \(revision)", "Tasks"])
        }

        XCTAssertEqual(model.creations, ["gallery": 1, "tasks": 1])
        XCTAssertEqual(model.mounts, lifetimes)
        XCTAssertTrue(model.dismantles.isEmpty, "invisibility and updated descriptors are not lifetime retirement")
        XCTAssertEqual(model.selection, "tasks")
        model.showShell = false
        try await until("actual shell removal dismantles its mounted content") { model.dismantles.count == 2 }
        XCTAssertEqual(Set(model.dismantles), Set(lifetimes.values))
        XCTAssertEqual(model.dismantles.count, 2)
    }

    private func tabController(in owner: UIViewController) -> UITabBarController? {
        if let tabs = owner as? UITabBarController { return tabs }
        return owner.children.lazy.compactMap { self.tabController(in: $0) }.first
    }

    private func until(_ description: String, condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(10)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("Timed out: \(description)")
        throw NSError(domain: "CobraTabHostTests", code: 1)
    }
}

@MainActor
private final class TabFixtureModel: ObservableObject {
    @Published var selection = "gallery"
    @Published var revision = 0
    @Published var dark = false
    @Published var showShell = true
    var controllers: [String: TabScrollController] = [:]
    var creations: [String: Int] = [:]
    var mounts: [String: UUID] = [:]
    var dismantles: [UUID] = []

    var tabs: [CobraTabDescriptor<String>] {
        [CobraTabDescriptor(id: "gallery", title: "Gallery \(revision)", systemImage: "square.grid.2x2"),
         CobraTabDescriptor(id: "tasks", title: "Tasks", systemImage: "checklist", badge: revision)]
    }

    func make(_ id: String) -> UIViewController {
        let controller = TabScrollController()
        controllers[id] = controller
        creations[id, default: 0] += 1
        return controller
    }
}

@MainActor
private struct TabFixture: View {
    @ObservedObject var model: TabFixtureModel
    var body: some View {
        if model.showShell {
            CobraTabHost(selection: $model.selection, tabs: model.tabs) { id in
                CobraControllerHost(factory: { model.make(id) },
                    onMount: { model.mounts[id] = $0 },
                    onDismantle: { model.dismantles.append($0) })
            }
            .tint(model.dark ? .orange : .blue)
            .preferredColorScheme(model.dark ? .dark : .light)
        }
    }
}

@MainActor
private final class TabScrollController: UIViewController {
    let scroll = UIScrollView()
    override func viewDidLoad() {
        super.viewDidLoad()
        scroll.frame = view.bounds
        scroll.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        scroll.contentSize = CGSize(width: 100, height: 2400)
        view.addSubview(scroll)
    }
}
