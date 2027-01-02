import PackagingSample
import UIKit
import XCTest
@testable import PackagingApp

/// Closes an alert or a sheet that has an alert over it, and reads what UIKit then presents.
@MainActor
final class StackedDismissalTests: XCTestCase {
    private(set) var probe = StackedDismissalProbe()
    private var root = UIViewController()
    /// The last page of `mount`, for a navigation controller to push.
    private var second = UIViewController()
    /// Every controller seen since `mount`. Keeping them stops UIKit from reusing an address.
    var seen: [UIViewController] { history.controllers }
    /// The same, once for each time it came on screen.
    var arrivals: [UIViewController] { history.arrivals }
    private var history = History()
    private var tearDownMount: (@MainActor () async -> Void)?
    private var isMeasuringLibraryOpenings = false
    private var suppressTimeoutFailure = false
    private var skipLateArrivalFollowUp = false
    private var onOpeningDeadline: ((Duration) -> Void)?

    private struct OpeningDeadlineError: Error {
        let elapsed: Duration
        let message: String
    }

    /// One for each `mount`, whose teardown looks at its own.
    private final class History {
        var controllers: [UIViewController] = []
        var arrivals: [UIViewController] = []
        var shown: [(controller: UIViewController, presenter: UIViewController?)] = []
    }

    func testClosingTheLowerAlertPresentsTheUpperOneAgainOnce() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        let first = try XCTUnwrap(presented.last)
        probe.open.remove("Lower")
        try await settles(["Upper"])
        XCTAssertFalse(presented.last === first)
        XCTAssertEqual(seen.map(name), ["Lower", "Upper", "Upper"])
        XCTAssertEqual(probe.received, [])

        probe.open.remove("Upper")
        try await settles([])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheLowerAlertOfAnotherScreenPresentsTheUpperOneAgainOnce() async throws {
        try await mount(["Lower"], ["Upper"])
        try await openInTurn("Lower", "Upper")
        probe.open.remove("Lower")
        try await settles(["Upper"])
        XCTAssertEqual(seen.map(name), ["Lower", "Upper", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheUpperAlertLeavesTheLowerOneWhereItIs() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        probe.open.remove("Upper")
        try await settles(["Lower"])
        XCTAssertEqual(seen.map(name), ["Lower", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingBothAlertsLeavesNone() async throws {
        // Compose lets go of the last one composed first.
        for screens in [[["Lower", "Upper"]], [["Upper", "Lower"]], [["Lower"], ["Upper"]], [["Upper"], ["Lower"]]] {
            try await mount(screens)
            try await openInTurn("Lower", "Upper")
            probe.open = []
            try await settles([])
            XCTAssertEqual(seen.map(name), ["Lower", "Upper"], "\(screens)")
            XCTAssertEqual(probe.received, [])
        }
    }

    func testClosingTheLowerAlertWhileTheUpperOneIsAppearingKeepsTheUpperOne() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower")
        probe.open.insert("Upper")
        try await eventually { self.presented.last.map { self.name($0) == "Upper" && $0.isBeingPresented } == true }
        probe.open.remove("Lower")
        try await settles(["Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheLowerAlertWhileTheUpperOneIsLeavingLeavesNone() async throws {
        try await mount(["Lower", "Upper"])
        try await openInTurn("Lower", "Upper")
        probe.open.remove("Upper")
        try await eventually { self.presented.last.map { self.name($0) == "Upper" && $0.isBeingDismissed } == true }
        probe.open.remove("Lower")
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Lower", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testChangingTheLowerAlertKeepsBoth() async throws {
        for screen in [["Lower", "Upper"], ["Upper", "Lower"]] {
            try await mount(screen)
            try await openInTurn("Lower", "Upper")
            probe.lowerTitle = "Lower changed"
            try await settles(["Lower changed", "Upper"])
            XCTAssertEqual(presented.map(name), ["Lower changed", "Upper"], "\(screen)")
            XCTAssertEqual(probe.received, [])
        }
    }

    func testRemovingASheetWithItsAlertLeavesNeither() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet", "Inside")
        probe.open = []
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Sheet", "Inside"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetWhileItsAlertIsAppearingLeavesNeither() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet")
        probe.open.insert("Inside")
        try await eventually { self.presented.last.map { self.name($0) == "Inside" && $0.isBeingPresented } == true }
        probe.open = []
        try await settles([])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetWhileItsAlertIsLeavingLeavesNeither() async throws {
        for sheet in ["Sheet", "Steps"] {
            try await mount([sheet])
            try await openInTurn(sheet, "Inside")
            probe.open.remove("Inside")
            try await eventually { self.presented.last.map { self.name($0) == "Inside" && $0.isBeingDismissed } == true }
            probe.open = []
            try await settles([])
            XCTAssertEqual(seen.map(name), [sheet, "Inside"])
            XCTAssertEqual(probe.received, sheet == "Steps" ? ["dismissed Steps"] : [])
        }
    }

    func testRemovingASheetDoesNotPresentAnAlertInsideItAgain() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet", "Inside")
        probe.open.remove("Sheet")
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Sheet", "Inside"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingOnlyTheAlertLeavesItsSheet() async throws {
        try await mount(["Sheet"])
        try await openInTurn("Sheet", "Inside")
        probe.open.remove("Inside")
        try await settles(["Sheet"])
        XCTAssertEqual(seen.map(name), ["Sheet", "Inside"])
        XCTAssertEqual(probe.received, [])
    }

    func testRemovingASheetPresentsAnAlertOfTheScreenBelowAgainOnce() async throws {
        try await mount(["Sheet", "Upper"])
        try await openInTurn("Sheet", "Upper")
        probe.open.remove("Sheet")
        try await settles(["Upper"])
        XCTAssertEqual(seen.map(name), ["Sheet", "Upper", "Upper"])
        XCTAssertEqual(probe.received, [])
    }

    func testDismissingAStepSheetPresentsAnAlertOfTheScreenBelowAgainOnce() async throws {
        try await mount(["Steps", "Upper"])
        try await openInTurn("Steps", "Upper")
        probe.open.remove("Steps")
        try await settles(["Upper"])
        XCTAssertEqual(seen.map(name), ["Steps", "Upper", "Upper"])
        XCTAssertEqual(probe.received, ["dismissed Steps"])
    }

    func testDismissingAStepSheetWithItsAlertLeavesNeither() async throws {
        try await mount(["Steps"])
        try await openInTurn("Steps", "Inside")
        probe.open = []
        try await settles([])
        XCTAssertEqual(seen.map(name), ["Steps", "Inside"])
        XCTAssertEqual(probe.received, ["dismissed Steps"])
    }

    func testClosingTheLowerSheetKeepsTheUpperSheetAndItsText() async throws {
        try await keepsTheUpperSheet("Over", over: "Sheet", page: "Over")
        probe.open.remove("Over")
        try await settles([], for: .seconds(4))
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheAlertBelowKeepsTheSheetAndItsText() async throws {
        try await keepsTheUpperSheet("Over", over: "Lower", page: "Over")
        probe.open.remove("Over")
        try await settles([], for: .seconds(4))
        XCTAssertEqual(probe.received, [])
    }

    func testClosingTheLowerSheetKeepsTheStepSheetAndItsStep() async throws {
        for lower in ["Sheet", "Steps", "Lower"] {
            try await keepsTheUpperSheet("Flow", over: lower, page: "Second") {
                self.probe.flowSteps = ["First", "Second"]
            }
            let callbacks = lower == "Steps" ? ["dismissed Steps"] : []
            let flow = try XCTUnwrap(presented.last as? UINavigationController)
            XCTAssertEqual(flow.viewControllers, [probe.controller(page: "First"), probe.controller(page: "Second")])
            XCTAssertEqual(flow.viewControllers.map { $0.viewIfLoaded?.window != nil }, [false, true], "Second is the visible step")
            XCTAssertEqual(probe.received, callbacks)
            probe.open.remove("Flow")
            try await settles([], for: .seconds(4))
            XCTAssertEqual(probe.received, callbacks + ["dismissed Flow"])
        }
    }

    func testChangingTheAlertBelowKeepsTheSheetAndItsText() async throws {
        for upper in ["Over", "Flow"] {
            let page = upper == "Flow" ? "First" : upper
            try await mount(["Lower", upper])
            try await openInTurn("Lower", upper)
            let first = try XCTUnwrap(presented.last)
            probe.write(text: "Kept", page: page)
            probe.lowerTitle = "Lower changed"
            try await settles(["Lower changed", upper])
            XCTAssertEqual(presented.map(name), ["Lower changed", upper])
            XCTAssertTrue(presented.contains { $0 === first }, upper)
            XCTAssertEqual(probe.draft(page: page), "Kept", upper)
            XCTAssertEqual(probe.received, [])
        }
    }

    func testClosingBothSheetsLeavesNeither() async throws {
        for (lower, upper) in [("Sheet", "Over"), ("Sheet", "Flow"), ("Lower", "Over"), ("Lower", "Flow"), ("Steps", "Over")] {
            for order in [[lower, upper], [upper, lower]] {
                try await mount(order + ["Upper"])
                try await openInTurn(lower, upper)
                PresentationRequests.shared.asked = []
                probe.open = []
                try await nothingReturns()
                XCTAssertEqual(seen.map(name), [lower, upper, "Upper"], "\(order)")
                let steps = [lower, upper].filter { $0 == "Steps" || $0 == "Flow" }.map { "dismissed \($0)" }
                XCTAssertEqual(probe.received, steps, "\(order)")
            }
        }
    }

    func testClosingASheetDoesNotPresentASheetInsideItAgain() async throws {
        for (lower, inside) in [("Sheet", "Child"), ("Sheet", "Child steps"), ("Steps", "Child"), ("Steps", "Child steps")] {
            try await mount([lower, "Upper"])
            try await openInTurn(lower, inside)
            PresentationRequests.shared.asked = []
            probe.open.remove(lower)
            XCTAssertTrue(probe.open.contains(inside), "It is still requested")
            try await nothingReturns()
            XCTAssertEqual(seen.map(name), [lower, inside, "Upper"])
            XCTAssertEqual(probe.received, lower == "Steps" ? ["dismissed Steps"] : [], "\(lower), \(inside)")
        }
    }

    /// The tab changes while two sheets of its screen are away. UIKit still presents them, over the tab controller,
    /// so they return in their order and hold up what opens in the other tab only until then.
    func testSheetsOfATabThatWasLeftReturnBeforeWhatOpensInTheNextTab() async throws {
        let tabs = UITabBarController()
        try await mount([["Sheet", "Over", "Flow"], ["Upper"]], in: tabs)
        try await openInTurn("Sheet", "Over", "Flow")
        for page in ["Over", "First"] { probe.write(text: "Kept", page: page) }
        probe.open.remove("Sheet")
        try await eventually { self.presented.first?.isBeingDismissed != false }
        tabs.selectedIndex = 1
        probe.open.insert("Upper")
        try await settles(["Over", "Flow", "Upper"])
        XCTAssertEqual(presented.map(name), ["Over", "Flow", "Upper"])
        XCTAssertEqual(tabs.selectedIndex, 1)
        for page in ["Over", "First"] { XCTAssertEqual(probe.draft(page: page), "Kept") }
        XCTAssertEqual(probe.received, [])
    }

    /// Compose does not update such a page, so what it asks for opens once the page is back.
    func testWhatOpensFromAPageInNoWindowWaitsForThatPageAndHoldsUpNothing() async throws {
        for container in [UINavigationController(), UITabBarController()] {
            try await mount([["Over"], ["Upper"]], in: container)
            showSecondPage(of: container)
            probe.open.insert("Over")
            try await settles([], for: .seconds(3))
            probe.open.insert("Upper")
            try await settles(["Upper"])
            probe.open.remove("Upper")
            try await settles([])
            showFirstPage(of: container)
            try await settles(["Over"])
            XCTAssertEqual(probe.received, [])
        }
    }

    /// "Flow" still waits for several seconds when its page has left the window.
    func testAPageThatLeavesTheWindowWhileItsSheetsReturnHoldsUpTheNextOneOnlyUntilThen() async throws {
        for container in [UINavigationController(), UITabBarController()] {
            try await mount([["Sheet", "Over", "Flow"], ["Upper"]], in: container)
            try await openInTurn("Sheet", "Over", "Flow")
            root.view.window?.layer.speed = 0.12
            probe.open.remove("Sheet")
            try await eventually(within: .seconds(20)) {
                self.presented.map(self.name) == ["Over"] && self.presented[0].isBeingPresented
            }
            showSecondPage(of: container)
            probe.open.insert("Upper")
            try await Task.sleep(for: .seconds(2.5))
            XCTAssertEqual(presented.map(name), ["Over"])
            XCTAssertEqual(presented.first?.isBeingPresented, true, "The others still wait for it")
            // A new alert that waits longer than 2 seconds for an arrival is reported, also without this.
            root.view.window?.layer.speed = 1
            try await settles(["Over", "Flow", "Upper"], within: .seconds(20))
            XCTAssertEqual(presented.map(name), ["Over", "Flow", "Upper"])
            XCTAssertEqual(probe.received, [])
        }
    }

    private func showSecondPage(of container: UIViewController) {
        (container as? UITabBarController)?.selectedIndex = 1
        (container as? UINavigationController)?.pushViewController(second, animated: false)
    }

    private func showFirstPage(of container: UIViewController) {
        (container as? UITabBarController)?.selectedIndex = 0
        (container as? UINavigationController)?.popToRootViewController(animated: false)
    }

    /// UIKit still attaches a sheet to the alert below it for some frames after that has left. Here it is 3 seconds.
    /// Compose forgets a page that belongs to no window for that long.
    func testASheetKeepsItsTextWhileUIKitIsSlowToDetachIt() async throws {
        // In the last, "Nested" is inside "Over", and both are detached late.
        for names in [["Lower", "Over"], ["Lower", "Flow"], ["Flow", "Lower", "Over"], ["Lower", "Over", "Nested"]] {
            let upper = names[names.count - 1]
            let page = upper == "Flow" ? "First" : upper
            try await mount(names.filter { $0 != "Nested" })
            probe.flowIsFullScreen = names[0] == "Flow"
            try await openInTurn(names)
            probe.write(text: "Kept", page: page)
            let first = try XCTUnwrap(presented.last)
            SlowDetachment.shared.start(.seconds(3))
            probe.open.remove("Lower")
            // "Nested" returns after "Over", so UIKit is held back for 3 seconds twice. That is on top of the usual 20s limit (#148).
            let late = upper == "Nested" ? 2 : 1
            try await settles(names.filter { $0 != "Lower" }, within: .seconds(20 + 3 * late))
            XCTAssertEqual(SlowDetachment.shared.count, late, "\(names)")
            XCTAssertTrue(presented.last === first, "\(names)")
            XCTAssertEqual(probe.draft(page: page), "Kept", "\(names)")
            XCTAssertEqual(probe.received, [], "\(names)")
        }
    }

    func testAChangedAlertWaitsWhileUIKitIsSlowToDetachTheSheetOverIt() async throws {
        for upper in ["Over", "Flow"] {
            let page = upper == "Flow" ? "First" : upper
            try await mount(["Lower", upper])
            try await openInTurn("Lower", upper)
            probe.write(text: "Kept", page: page)
            SlowDetachment.shared.start(.seconds(3))
            probe.lowerTitle = "Lower changed"
            try await settles(["Lower changed", upper])
            XCTAssertEqual(SlowDetachment.shared.count, 1)
            XCTAssertEqual(presented.map(name), ["Lower changed", upper])
            XCTAssertEqual(probe.draft(page: page), "Kept")
            XCTAssertEqual(probe.received, [])
        }
    }

    /// The step sheet in the middle closes while all three are away and UIKit still attaches each to the one below.
    func testClosingAStepSheetThatIsAwayKeepsTheOrderOfTheOthers() async throws {
        try await mount(["Lower", "Over", "Flow", "Steps"])
        try await openInTurn("Lower", "Over", "Flow", "Steps")
        probe.write(text: "Kept", page: "Over")
        let middle = try XCTUnwrap(presented.first { name($0) == "Flow" })
        let top = try XCTUnwrap(presented.last)
        SlowDetachment.shared.start(.seconds(2))
        probe.open.remove("Lower")
        try await eventually { SlowDetachment.shared.count > 0 }
        XCTAssertTrue(top.presentingViewController === middle, "UIKit still attaches the upper one to it")
        probe.open.remove("Flow")
        try await settles(["Over", "Steps"])
        XCTAssertEqual(presented.map(name), ["Over", "Steps"])
        XCTAssertEqual(probe.draft(page: "Over"), "Kept")
        XCTAssertEqual(probe.received, ["dismissed Flow"])
    }

    func testClosingTheLowestOfThreeKeepsBothOthers() async throws {
        for third in ["Flow", "Nested", "Upper"] {
            try await mount(["Sheet", "Over", "Flow", "Upper"])
            try await openInTurn("Sheet", "Over", third)
            probe.write(text: "Kept", page: "Over")
            probe.open.remove("Sheet")
            try await settles(["Over", third])
            XCTAssertEqual(probe.draft(page: "Over"), "Kept")
            XCTAssertEqual(probe.received, [])
            XCTAssertEqual(presented.map(name), ["Over", third])
        }
    }

    func testClosingBelowAnAlertKeepsTheSheetOverIt() async throws {
        for upper in ["Over", "Flow"] {
            try await keepsSheets([upper], of: ["Sheet", "Lower", upper], leaving: ["Lower", upper])
        }
    }

    func testClosingASheetWithItsAlertKeepsTheSheetOverThatAlert() async throws {
        for upper in ["Over", "Flow"] {
            try await keepsSheets([upper], of: ["Sheet", "Inside", upper], leaving: [upper])
        }
    }

    func testClosingTheAlertBelowTwoSheetsKeepsBoth() async throws {
        try await keepsSheets(["Over", "Flow"], of: ["Lower", "Over", "Flow"], leaving: ["Over", "Flow"])
    }

    func testClosingAnAlertBelowAnotherAlertKeepsTheSheetOverBoth() async throws {
        for upper in ["Over", "Flow"] {
            // The one composed first asks first.
            for screen in [["Lower", "Upper", upper], ["Lower", upper, "Upper"]] {
                try await keepsSheets([upper], of: ["Lower", "Upper", upper], composed: screen, leaving: ["Upper", upper])
            }
        }
        try await keepsSheets(["Over", "Flow"], of: ["Lower", "Over", "Upper", "Flow"], leaving: ["Over", "Upper", "Flow"])
    }

    func testClosingBelowAnAlertBetweenTwoSheetsKeepsAll() async throws {
        try await keepsSheets(["Over", "Flow"], of: ["Steps", "Over", "Lower", "Flow"], leaving: ["Over", "Lower", "Flow"])
    }

    func testClosingTheLowerTwoOfThreeKeepsTheSheetOverBoth() async throws {
        for (lowest, middle) in [("Sheet", "Lower"), ("Lower", "Upper"), ("Lower", "Sheet")] {
            for (upper, page) in [("Over", "Over"), ("Flow", "First")] {
                // Compose lets go of the last one composed first.
                for screen in [[lowest, middle, upper], [middle, lowest, upper]] {
                    try await mount(screen)
                    try await openInTurn(lowest, middle, upper)
                    let first = try XCTUnwrap(presented.last)
                    probe.write(text: "Kept", page: page)
                    probe.open = [upper]
                    try await settles([upper])
                    XCTAssertTrue(presented.last === first, "The same sheet returns, \(screen)")
                    XCTAssertEqual(probe.draft(page: page), "Kept", "\(screen)")
                    XCTAssertEqual(probe.received, [])
                }
            }
        }
    }

    func testClosingTheMiddleOfThreeKeepsTheLowestAndTheUppermost() async throws {
        try await mount(["Sheet", "Over", "Flow"])
        try await openInTurn("Sheet", "Over", "Flow")
        probe.write(text: "Kept", page: "First")
        probe.open.remove("Over")
        try await settles(["Sheet", "Flow"])
        XCTAssertEqual(probe.draft(page: "First"), "Kept")
        XCTAssertEqual(probe.received, [])
    }

    func testClosingBelowASheetAndAFullScreenFlowKeepsBothInTheirOrder() async throws {
        // The one composed first asks first.
        for screen in [["Sheet", "Flow", "Over"], ["Sheet", "Over", "Flow"]] {
            try await keepsSheets(
                ["Over", "Flow"], of: ["Sheet", "Over", "Flow"], composed: screen, leaving: ["Over", "Flow"], fullScreen: true
            )
        }
    }

    func testClosingBelowAnAlertAndAFullScreenFlowKeepsBothInTheirOrder() async throws {
        try await keepsSheets(
            ["Flow"], of: ["Sheet", "Upper", "Flow"], composed: ["Sheet", "Flow", "Upper"], leaving: ["Upper", "Flow"],
            fullScreen: true
        )
    }

    func testAFullScreenFlowOpenedWhenTheLowerSheetClosesGoesOverTheSheetThatReturns() async throws {
        try await mount(["Sheet", "Flow", "Over"])
        probe.flowIsFullScreen = true
        try await openInTurn("Sheet", "Over")
        let first = try XCTUnwrap(presented.last)
        probe.write(text: "Kept", page: "Over")
        probe.open = ["Over", "Flow"]
        try await settles(["Over", "Flow"])
        XCTAssertEqual(presented.map(name), ["Over", "Flow"])
        XCTAssertTrue(presented.first === first)
        XCTAssertEqual(probe.draft(page: "Over"), "Kept")
        XCTAssertEqual(probe.received, [])
    }

    /// The flow has covered the screen of the newcomers by then, and taken it out of the window.
    func testWhatOpensWhileAFullScreenFlowReturnsGoesOverItInTurn() async throws {
        for (names, newcomers) in [
            (["Flow"], ["Upper"]), (["Flow"], ["Over"]), (["Flow"], ["Over", "Upper"]), (["Lower", "Flow"], ["Upper"]),
        ] {
            for screen in [["Sheet"] + names + newcomers, newcomers + names.reversed() + ["Sheet"]] {
                try await mount(screen)
                probe.flowIsFullScreen = true
                try await openInTurn(["Sheet"] + names)
                let first = try XCTUnwrap(presented.last)
                probe.write(text: "Kept", page: "First")
                probe.open = Set(names + newcomers)
                try await settles(names + newcomers)
                XCTAssertEqual(presented.prefix(names.count).map(name), names, "\(screen)")
                XCTAssertTrue(presented[names.count - 1] === first, "The same flow returns, \(screen)")
                XCTAssertEqual(probe.draft(page: "First"), "Kept")
                XCTAssertEqual(probe.received, [])
            }
        }
    }

    func testChangingAnAlertThatHasJustReturnedKeepsItsPlace() async throws {
        for fullScreen in [false, true] {
            for screen in [["Sheet", "Lower", "Flow"], ["Sheet", "Flow", "Lower"]] {
                try await mount(screen)
                probe.flowIsFullScreen = fullScreen
                try await openInTurn("Sheet", "Lower", "Flow")
                probe.write(text: "Kept", page: "First")
                probe.open.remove("Sheet")
                try await eventually { self.presented.map(self.name) == ["Lower"] && self.presented[0].isBeingPresented }
                probe.lowerTitle = "Lower changed"
                try await settles(["Lower changed", "Flow"])
                XCTAssertEqual(presented.map(name), ["Lower changed", "Flow"], "\(screen), full screen: \(fullScreen)")
                XCTAssertEqual(probe.draft(page: "First"), "Kept")
                XCTAssertEqual(probe.received, [])
            }
        }
    }

    /// Without its Close, or with another background, it is a new sheet, which takes the place of the old one.
    func testChangingASheetKeepsItsPlaceBelowWhatIsOverIt() async throws {
        let changes: [(String, (StackedDismissalProbe) -> Void)] = [
            ("no Close", { $0.overTitle = nil }), ("background", { $0.overIsMaterial = true }),
        ]
        for (change, apply) in changes {
            // Without and with another sheet that closes in the same state change.
            for names in [["Over", "Upper"], ["Over", "Flow"], ["Sheet", "Over", "Flow"]] {
                for screen in [names, names.reversed()] {
                    let label = "\(change), \(screen)"
                    try await mount(screen)
                    try await openInTurn(names)
                    let old = try XCTUnwrap(presented.first { name($0) == "Over" })
                    let flow = presented.first { name($0) == "Flow" }
                    if flow != nil { probe.write(text: "Kept", page: "First") }
                    apply(probe)
                    probe.open.remove("Sheet")
                    let left = names.filter { $0 != "Sheet" }
                    try await eventually { self.presented.contains { self.name($0) == "Over" && $0 !== old } }
                    try await settles(left)
                    XCTAssertEqual(presented.map(name), left, label)
                    XCTAssertFalse(presented.contains { $0 === old }, label)
                    if let flow {
                        XCTAssertTrue(presented.last === flow, "The same flow returns, \(label)")
                        XCTAssertEqual(probe.draft(page: "First"), "Kept", label)
                    }
                    XCTAssertEqual(probe.received, [], label)
                }
            }
        }
    }

    /// UIKit accepts nothing over the flow until it has arrived. A full-screen one covers the screen by then.
    func testWhatOpensWhileAFlowArrivesGoesOverIt() async throws {
        for fullScreen in [true, false] {
            for returns in [true, false] {
                for newcomers in [["Upper"], ["Over"], ["Over", "Upper"]] {
                    for screen in [["Sheet", "Flow"] + newcomers, newcomers.reversed() + ["Flow", "Sheet"]] {
                        let label = "\(screen), full screen: \(fullScreen), returns: \(returns)"
                        try await mount(screen)
                        probe.flowIsFullScreen = fullScreen
                        if returns { try await openInTurn("Sheet", "Flow") }
                        probe.open = ["Flow"]
                        try await eventually { self.presented.map(self.name) == ["Flow"] && self.presented[0].isBeingPresented }
                        probe.open.formUnion(newcomers)
                        try await settles(["Flow"] + newcomers)
                        XCTAssertEqual(presented.first.map(name), "Flow", label)
                        XCTAssertEqual(probe.received, [], label)
                    }
                }
            }
        }
    }

    func testWhatOpensFromAScreenUnderAFullScreenFlowGoesOverIt() async throws {
        for newcomer in ["Upper", "Over"] {
            try await mount(["Flow", newcomer])
            probe.flowIsFullScreen = true
            try await openInTurn("Flow", newcomer)
            probe.open.remove(newcomer)
            try await settles(["Flow"])
            XCTAssertEqual(probe.received, [])
        }
    }

    /// One that kept its turn would hold up everything that opens later in the same window.
    func testAlertsAndSheetsStillOpenAfterSeveralHaveReturned() async throws {
        try await mount(["Sheet", "Lower", "Over", "Flow", "Upper"])
        for fullScreen in [true, false] {
            probe.flowIsFullScreen = fullScreen
            try await openInTurn("Sheet", "Lower", "Over", "Flow")
            probe.open = ["Lower", "Over", "Flow", "Upper"]
            try await settles(["Lower", "Over", "Flow", "Upper"])
            XCTAssertEqual(presented.map(name), ["Lower", "Over", "Flow", "Upper"])
            probe.open = []
            try await settles([])
            for name in ["Upper", "Over", "Flow"] {
                try await openInTurn(name)
                probe.open = []
                try await settles([])
            }
        }
        XCTAssertEqual(probe.received, Array(repeating: "dismissed Flow", count: 4))
    }

    func testAFlowThatChangesToFullScreenKeepsItsPlace() async throws {
        // Without and with another sheet that closes in the same state change.
        for names in [["Flow", "Over"], ["Sheet", "Flow", "Over"], ["Flow", "Over", "Upper"]] {
            for screen in [names, names.reversed()] {
                try await mount(screen)
                try await openInTurn(names)
                let over = try XCTUnwrap(presented.first { name($0) == "Over" })
                probe.write(text: "Kept", page: "Over")
                probe.flowIsFullScreen = true
                probe.open.remove("Sheet")
                let left = names.filter { $0 != "Sheet" }
                try await eventually { self.presented.contains { $0.modalPresentationStyle == .overFullScreen } }
                try await settles(left)
                XCTAssertEqual(presented.map(name), left, "\(screen)")
                XCTAssertTrue(presented.contains { $0 === over }, "The same sheet returns, \(screen)")
                XCTAssertEqual(probe.draft(page: "Over"), "Kept")
                // Compose looks twice a second whether its page is still on screen, and otherwise forgets it.
                try await Task.sleep(for: .seconds(1))
                XCTAssertEqual(probe.draft(page: "Over"), "Kept")
                XCTAssertEqual(probe.received, [])
            }
        }
    }

    /// Something that never finishes must not hold up the rest for ever.
    func testASheetThatCannotReturnIsReportedAndHoldsNothingUp() async throws {
        try await mount(["Sheet", "Over", "Flow", "Upper"])
        try await openInTurn("Sheet", "Over", "Flow")
        probe.open.remove("Sheet")
        try await eventually { self.presented.map(self.name) == ["Over"] && self.presented[0].isBeingPresented }
        root.view.window?.layer.speed = 0.001
        try await eventually(within: .seconds(40)) { !self.probe.received.isEmpty }
        XCTAssertEqual(presented.first?.isBeingPresented, true, "It is still arriving")
        root.view.window?.layer.speed = 1
        try await settles(["Over"], within: .seconds(30))
        XCTAssertEqual(probe.received, ["request Flow", "dismissed Flow"])
        probe.open.insert("Upper")
        try await settles(["Over", "Upper"])
    }

    /// 12 seconds is within the limit of the library, so it still waits and the sheet returns.
    func testASheetReturnsAfterADismissalThatTakesLong() async throws {
        try await mount(["Sheet", "Over"])
        try await openInTurn("Sheet", "Over")
        probe.write(text: "Kept", page: "Over")
        root.view.window?.layer.speed = 0.001
        probe.open.remove("Sheet")
        try await Task.sleep(for: .seconds(12))
        XCTAssertEqual(presented.first?.isBeingDismissed, true, "They are still leaving")
        XCTAssertEqual(probe.received, [])
        root.view.window?.layer.speed = 1
        try await settles(["Over"], within: .seconds(30))
        XCTAssertEqual(probe.draft(page: "Over"), "Kept")
        XCTAssertEqual(probe.received, [])
    }

    /// The library waits 20 seconds for UIKit. After that the caller hears that its sheet has closed. The sample then
    /// withdraws it. `IosStackedDismissalTest` checks that the library itself does not ask for it again.
    func testASheetIsReportedAsClosedWhenTheDismissalDoesNotEnd() async throws {
        for (upper, calls) in [("Over", ["request Over"]), ("Flow", ["request Flow", "dismissed Flow"])] {
            try await mount(["Sheet", upper, "Upper"])
            try await openInTurn("Sheet", upper)
            root.view.window?.layer.speed = 0.0001
            probe.open.remove("Sheet")
            try await eventually(within: .seconds(40)) { self.probe.received == calls }
            XCTAssertEqual(presented.first?.isBeingDismissed, true, "They are still leaving")
            root.view.window?.layer.speed = 1
            try await settles([])
            XCTAssertEqual(probe.received, calls)
            // Nothing is left that would hold up another.
            try await openInTurn("Upper")
        }
    }

    /// Waiting for a slow animation of another sheet is not a refusal, so within the limit of 20 seconds it uses no retry.
    func testASheetReturnsWhenTheOneBelowItTakesLongerThanTheRetriesToArrive() async throws {
        for upper in ["Flow", "Nested"] {
            try await mount(["Sheet", "Over", "Flow"])
            try await openInTurn("Sheet", "Over", upper)
            let before = Array(presented.dropFirst())
            // "Nested" is inside "Over", which is away itself for a moment.
            let pages = ["Over", upper == "Flow" ? "First" : upper]
            pages.forEach { probe.write(text: "Kept \($0)", page: $0) }
            root.view.window?.layer.speed = 0.12
            probe.open.remove("Sheet")
            try await settles(["Over", upper], within: .seconds(40))
            XCTAssertEqual(presented, before)
            pages.forEach { XCTAssertEqual(probe.draft(page: $0), "Kept \($0)") }
            XCTAssertEqual(probe.received, [])
        }
    }

    /// The flow is kept in its screen while it is away. UIKit would give the new height to the sheet around that screen.
    func testANewHeightOfAFlowThatIsAwayIsNotGivenToTheSheetAroundItsScreen() async throws {
        try await mount([[]])
        let outer = probe.createScreen(names: ["Sheet", "Flow"])
        outer.modalPresentationStyle = .pageSheet
        let around = try XCTUnwrap(outer.sheetPresentationController)
        around.detents = [.large()]
        root.present(outer, animated: true)
        try await eventually { self.presented == [outer] && !outer.isBeingPresented }
        for name in ["Sheet", "Flow"] {
            probe.open.insert(name)
            try await eventually { self.presented.last.map { self.name($0) == name && !$0.isBeingPresented } ?? false }
        }
        let flow = try XCTUnwrap(presented.last)
        probe.open.remove("Sheet")
        try await eventually { flow.parent != nil }
        probe.flowIsHalfHeight = true
        try await eventually { self.presented == [outer, flow] && !flow.isBeingPresented }
        XCTAssertEqual(around.detents.map(\.identifier), [.large])
        XCTAssertEqual(flow.sheetPresentationController?.detents.map(\.identifier), [.medium])
        XCTAssertEqual(probe.received, [])
        probe.open = []
        try await eventually { self.presented == [outer] }
        root.dismiss(animated: true)
    }

    func testClosingTheUpperSheetWhileItIsAwayLeavesNone() async throws {
        for (lower, upper) in [("Sheet", "Over"), ("Sheet", "Flow"), ("Lower", "Over"), ("Lower", "Flow")] {
            try await mount([lower, upper])
            try await openInTurn(lower, upper)
            PresentationRequests.shared.asked = []
            probe.open.remove(lower)
            try await eventually { self.presented.first?.isBeingDismissed != false }
            probe.open.remove(upper)
            try await settles([], for: .seconds(4))
            XCTAssertEqual(PresentationRequests.shared.asked.map(name), [], "UIKit was not even asked to present one again")
            XCTAssertEqual(probe.received, upper == "Flow" ? ["dismissed Flow"] : [], lower)
        }
    }

    /// The first change waits for the upper sheet to arrive, and the second one comes meanwhile.
    func testChangingASheetTwiceWhileAnotherArrivesKeepsItsPlace() async throws {
        for upper in ["Upper", "Flow"] {
            try await mount(["Over", upper])
            try await openInTurn("Over")
            let old = try XCTUnwrap(presented.first)
            probe.open.insert(upper)
            try await eventually { self.presented.last?.isBeingPresented == true && self.presented.count == 2 }
            probe.overIsMaterial = true
            try await eventually { self.probe.overWasGivenMaterial }
            XCTAssertEqual(presented.last?.isBeingPresented, true, "It still arrives")
            probe.overIsMaterial = false
            try await eventually { self.presented.contains { self.name($0) == "Over" && $0 !== old } }
            try await settles(["Over", upper])
            XCTAssertEqual(presented.map(name), ["Over", upper])
            XCTAssertEqual(probe.received, [])
        }
    }

    func testClosingTheUpperSheetWhileItReturnsLeavesNone() async throws {
        for (lower, upper) in [("Sheet", "Over"), ("Sheet", "Flow"), ("Lower", "Over"), ("Lower", "Flow")] {
            try await mount([lower, upper])
            try await openInTurn(lower, upper)
            probe.open.remove(lower)
            try await eventually { self.presented.map(self.name) == [upper] && self.presented[0].isBeingPresented }
            probe.open.remove(upper)
            try await settles([])
            XCTAssertEqual(probe.received, upper == "Flow" ? ["dismissed Flow"] : [], lower)
        }
    }

    func testAStepAddedWhileTheStepSheetIsAwayIsThereWhenItReturns() async throws {
        try await mount(["Sheet", "Flow"])
        try await openInTurn("Sheet", "Flow")
        probe.write(text: "Kept", page: "First")
        probe.open.remove("Sheet")
        try await eventually { self.presented.first?.isBeingDismissed != false }
        probe.flowSteps = ["First", "Second"]
        try await settles(["Flow"])
        XCTAssertEqual((presented.last as? UINavigationController)?.viewControllers.count, 2)
        XCTAssertEqual(probe.draft(page: "First"), "Kept")
        XCTAssertEqual(probe.received, [])
    }

    /// Opens `upper` over `lower`, writes in it, closes `lower`, and finds the same sheet with its text.
    private func keepsTheUpperSheet(
        _ upper: String, over lower: String, page: String, prepare: () -> Void = {}
    ) async throws {
        try await mount([lower, upper])
        try await openInTurn(lower, upper)
        let first = try XCTUnwrap(presented.last)
        prepare()
        try await eventually { self.probe.draft(page: page) != nil }
        try await settles([lower, upper])
        probe.write(text: "Kept", page: page)
        probe.open.remove(lower)
        try await settles([upper])
        XCTAssertTrue(presented.last === first, "The same sheet returns")
        XCTAssertEqual(probe.draft(page: page), "Kept")
        // Compose looks twice a second whether its page is still on screen, and otherwise forgets it.
        try await Task.sleep(for: .seconds(1))
        XCTAssertEqual(probe.draft(page: page), "Kept")
        XCTAssertFalse(probe.received.contains { $0.hasSuffix(upper) })
    }

    /// Opens `names` in turn, closes the lowest, and finds `left`, with the same `sheets` and their text.
    private func keepsSheets(
        _ sheets: [String], of names: [String], composed screen: [String]? = nil, leaving left: [String],
        fullScreen: Bool = false
    ) async throws {
        try await mount(screen ?? names.filter { $0 != "Inside" })
        probe.flowIsFullScreen = fullScreen
        try await openInTurn(names)
        let before = presented.filter { sheets.contains(name($0)) }
        XCTAssertEqual(before.count, sheets.count)
        let pages = sheets.map { $0 == "Flow" ? "First" : $0 }
        for page in pages { probe.write(text: "Kept", page: page) }
        probe.open.remove(names[0])
        try await settles(left)
        XCTAssertEqual(presented.map(name), left, "They return in the order they had")
        for sheet in before { XCTAssertTrue(presented.contains { $0 === sheet }, "The same sheet returns") }
        for page in pages { XCTAssertEqual(probe.draft(page: page), "Kept") }
        XCTAssertEqual(probe.received, names[0] == "Steps" ? ["dismissed Steps"] : [])
    }

    var presented: [UIViewController] {
        Array(sequence(first: root, next: \.presentedViewController).dropFirst())
    }

    func name(_ controller: UIViewController) -> String {
        (controller as? UIAlertController)?.title ?? probe.sheetName(controller: controller) ?? (controller is UINavigationController ? "Steps" : "Sheet")
    }

    func mount(_ screens: [String]...) async throws { try await mount(screens) }

    func testMeasureAtLeastOneHundredLibraryOpenings() async throws {
        try XCTSkipUnless(
            ProcessInfo.processInfo.environment["COBRA_RUN_STACKED_MEASUREMENT"] == "1",
            "Set COBRA_RUN_STACKED_MEASUREMENT=1 to run the 100+-opening measurement"
        )
        PresentationRequests.shared.beginCapturingOpenings()
        isMeasuringLibraryOpenings = true
        suppressTimeoutFailure = true
        defer {
            isMeasuringLibraryOpenings = false
            suppressTimeoutFailure = false
            _ = PresentationRequests.shared.endCapturingOpenings()
        }
        var abortedSteps = 0
        for _ in 1...7 {
            for step: @MainActor () async throws -> Void in [
                { try await self.testClosingTheLowerAlertPresentsTheUpperOneAgainOnce() },
                { try await self.testClosingBelowAnAlertKeepsTheSheetOverIt() },
                { try await self.testClosingBelowAnAlertAndAFullScreenFlowKeepsBothInTheirOrder() },
            ] {
                try Task.checkCancellation()
                do {
                    try await step()
                } catch is OpeningDeadlineError {
                    abortedSteps += 1
                } catch {
                    await finishCurrentMount()
                    throw error
                }
                await finishCurrentMount()
                try Task.checkCancellation()
            }
        }
        try Task.checkCancellation()
        let openings = PresentationRequests.shared.endCapturingOpenings()
        let alerts = openings.filter { $0.kind == "alert" }
        let sheets = openings.filter { $0.kind == "pageSheet" }
        let alertOrPageSheet = openings.filter { $0.kind == "alert" || $0.kind == "pageSheet" }
        let qualifying = alertOrPageSheet.filter {
            $0.outcome == .completed
                || $0.outcome == .timedOut
                || ($0.outcome == .interrupted && $0.duration > .seconds(5))
        }
        let completedQualifying = alertOrPageSheet.filter { $0.outcome == .completed }
        let timedOutQualifying = alertOrPageSheet.filter { $0.outcome == .timedOut }
        let slowInterruptedQualifying = alertOrPageSheet.filter {
            $0.outcome == .interrupted && $0.duration > .seconds(5)
        }
        let slowCompletedQualifying = completedQualifying.filter { $0.duration > .seconds(5) }
        let fullScreen = openings.filter { $0.kind == "fullScreen" }
        let maxCompletedFullScreen = fullScreen.filter { $0.outcome == .completed }.map(\.duration).max() ?? .zero
        let refused = openings.filter { $0.outcome == .refused }
        let detached = openings.filter { $0.outcome == .immediatelyDetached }
        let interrupted = openings.filter { $0.outcome == .interrupted }
        let timedOutAll = openings.filter { $0.outcome == .timedOut }
        let maxCompletedQualifying = completedQualifying.map(\.duration).max() ?? .zero
        func seconds(_ duration: Duration) -> String {
            let c = duration.components
            return String(format: "%.2fs", Double(c.seconds) + Double(c.attoseconds) / 1e18)
        }
        let slowTotal = slowCompletedQualifying.count + timedOutQualifying.count + slowInterruptedQualifying.count
        print(
            "[StackedDismissalTests] validSample=\(qualifying.count >= 100) "
                + "qualifyingAlertOrSheet=\(qualifying.count) alerts=\(alerts.count) sheets=\(sheets.count) "
                + "completedQualifying=\(completedQualifying.count) "
                + "slowQualifying(>5s)=\(slowTotal) "
                + "slowCompletedQualifying=\(slowCompletedQualifying.count) "
                + "timedOutQualifying=\(timedOutQualifying.count) "
                + "slowInterruptedQualifying=\(slowInterruptedQualifying.count) "
                + "maxCompletedQualifying=\(seconds(maxCompletedQualifying)) "
                + "fullScreen=\(fullScreen.count) maxCompletedFullScreen=\(seconds(maxCompletedFullScreen)) "
                + "refused=\(refused.count) immediatelyDetached=\(detached.count) "
                + "interrupted=\(interrupted.count) abortedSteps=\(abortedSteps)"
        )
        for (offset, item) in openings.enumerated()
            where item.outcome != .completed || item.duration > .seconds(5) {
            print(
                "[StackedDismissalTests] DETAIL index=\(offset + 1) kind=\(item.kind) "
                    + "title=\(item.title) outcome=\(item.outcome.rawValue) "
                    + "duration=\(seconds(item.duration)) "
                    + "isBeingPresented=\(item.isBeingPresented) hasPresenter=\(item.hasPresenter)"
            )
        }
        XCTAssertGreaterThanOrEqual(
            qualifying.count, 100, "INVALID undersized library sample: \(qualifying.count) < 100"
        )
        if !timedOutAll.isEmpty || abortedSteps > 0 {
            throw XCTSkip(
                "UIKit or presentation timed out during library measurement "
                    + "(timedOut=\(timedOutAll.count), abortedSteps=\(abortedSteps))"
            )
        }
    }

    func testASheetThatNeverArrivesStillFailsAfterThe20SecondWait() async throws {
        try await mount(["Sheet"])
        PresentationRequests.shared.blockPresentations = true
        skipLateArrivalFollowUp = true
        probe.open.insert("Sheet")
        var failedAt: Duration?
        onOpeningDeadline = { failedAt = $0 }
        defer {
            PresentationRequests.shared.blockPresentations = false
            skipLateArrivalFollowUp = false
            onOpeningDeadline = nil
        }
        let options = XCTExpectedFailure.Options()
        options.isStrict = true
        options.issueMatcher = { issue in
            issue.compactDescription.contains("limit 20.00s")
                && issue.compactDescription.contains("On screen: []")
                && issue.compactDescription.contains("request Sheet")
        }
        XCTExpectFailure("AC3 proof (#148): a sheet kept from opening fails settles at the 20s opening deadline", options: options)
        do {
            try await settles(["Sheet"])
            XCTFail("Expected settles to throw OpeningDeadlineError when Sheet is kept from opening")
        } catch is OpeningDeadlineError {
            // Expected once the 20s opening deadline expires.
        }
        let elapsed = try XCTUnwrap(failedAt)
        XCTAssertGreaterThanOrEqual(elapsed, .seconds(20))
    }

    private func finishCurrentMount() async {
        guard let clean = tearDownMount else { return }
        tearDownMount = nil
        await clean()
    }

    /// Each of `screens` is a Compose controller of its own, all in one window.
    func mount(_ screens: [[String]], in container: UIViewController? = nil) async throws {
        await finishCurrentMount()
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = try XCTUnwrap(scenes.first)
        let originalKeyWindow = scene.windows.first(where: \.isKeyWindow)
        let hiddenWindows = scene.windows.filter { !$0.isHidden }
        hiddenWindows.forEach { $0.isHidden = true }
        let window = UIWindow(windowScene: scene)
        let probe = StackedDismissalProbe()
        let root = AppearingController()
        let history = History()
        (self.probe, self.root, self.history) = (probe, root, history)
        tearDownMount = { @MainActor in
            PresentationRequests.shared.finalizeBeforeTeardown()
            window.layer.speed = 1
            SlowDetachment.shared.stop()
            probe.open = []
            // A test that ended early can leave some on their way. Hidden meanwhile, the window can disturb the next test.
            @MainActor func isAtRest() -> Bool {
                root.presentedViewController == nil && root.transitionCoordinator == nil
                    // A sheet that is to return has a parent until the library lets go of it.
                    && history.controllers.allSatisfy { !$0.isBeingDismissed && $0.presentingViewController == nil && $0.parent == nil }
            }
            @MainActor func rests(within limit: Duration) async -> Bool {
                let end = ContinuousClock.now + limit
                while !isAtRest(), ContinuousClock.now < end { try? await Task.sleep(for: .milliseconds(20)) }
                return isAtRest()
            }
            if await !rests(within: .seconds(5)) {
                if root.presentedViewController != nil { root.dismiss(animated: false) }
                let isOver = await rests(within: .seconds(5))
                XCTAssertTrue(isOver, "UIKit or the library has not finished what this test began")
            }
            window.isHidden = true
            window.rootViewController = nil
            hiddenWindows.forEach { $0.isHidden = false }
            originalKeyWindow?.makeKeyAndVisible()
            PresentationRequests.shared.stop()
        }
        addTeardownBlock { @MainActor in
            await self.finishCurrentMount()
        }
        PresentationRequests.shared.record()
        window.rootViewController = root
        window.makeKeyAndVisible()
        // So that nothing is opened over a screen that is still appearing.
        try await eventually { root.hasAppeared }
        let pages = screens.map { probe.createScreen(names: $0) }
        second = pages.last ?? root
        (container as? UITabBarController)?.viewControllers = pages
        (container as? UINavigationController)?.viewControllers = [pages[0]]
        for screen in container.map({ [$0] }) ?? pages {
            root.addChild(screen)
            screen.view.frame = root.view.bounds
            root.view.addSubview(screen.view)
            screen.didMove(toParent: root)
            try await eventually { screen.viewIfLoaded?.window != nil && root.transitionCoordinator == nil }
        }
    }

    private func openInTurn(_ names: String...) async throws { try await openInTurn(names) }

    private func openInTurn(_ names: [String]) async throws {
        for (index, name) in names.enumerated() {
            probe.open.insert(name)
            try await settles(Array(names[...index]))
        }
        XCTAssertEqual(presented.map(name), names, "Each is over the one before")
    }

    /// Waits for exactly `names` to be up and at rest, in any order, then checks that they stay so.
    /// Defaults to 20 seconds: #148 reported ~9s completed openings on iOS 27.0, and plain UIKit alone reproduced
    /// stalled openings past the 5s threshold on iOS 27.2.
    func settles(
        _ names: [String], within limit: Duration? = nil, for rest: Duration = .milliseconds(500),
        file: StaticString = #filePath, line: UInt = #line
    ) async throws {
        let expected = names.sorted()
        try await eventually(
            within: limit, forOpening: !names.isEmpty && limit == nil, file: file, line: line
        ) { self.onScreen == expected }
        let end = ContinuousClock.now + rest
        while ContinuousClock.now < end {
            try await Task.sleep(for: .milliseconds(20))
            note()
            guard onScreen == expected else { break }
        }
        XCTAssertEqual(onScreen, expected, file: file, line: line)
    }

    /// Whatever would still return has come up, or has given up and said so, once its 120 frames of retries are
    /// over. Something that still waited would then hold up the alert "Upper", because it asked first. That does not
    /// show it for what is inside a sheet that has gone, since nothing waits for a screen that is in no window.
    /// The library test of a sheet inside one that closes checks that it is not left waiting.
    private func nothingReturns(file: StaticString = #filePath, line: UInt = #line) async throws {
        try await settles([], for: .seconds(4), file: file, line: line)
        probe.open.insert("Upper")
        try await settles(["Upper"], file: file, line: line)
        probe.open.remove("Upper")
        try await settles([], file: file, line: line)
        let asked = PresentationRequests.shared.asked.map(name)
        XCTAssertEqual(asked, ["Upper"], "UIKit was not even asked to present anything else", file: file, line: line)
    }

    private var onScreen: [String] {
        presented.map { controller in
            var state = ""
            if controller.isBeingPresented { state += " arriving" }
            if controller.isBeingDismissed { state += " leaving" }
            if controller.viewIfLoaded?.window == nil { state += " without a window" }
            return name(controller) + state
        }.sorted()
    }

    private func note() {
        for controller in presented where !seen.contains(where: { $0 === controller }) { history.controllers.append(controller) }
        let now = presented.map { (controller: $0, presenter: $0.presentingViewController) }
        // Without a presenter it is only leaving: UIKit can clear that before the one below lets go of it.
        history.arrivals += now.filter { new in
            new.presenter != nil && !history.shown.contains { $0.controller === new.controller && $0.presenter === new.presenter }
        }.map(\.controller)
        history.shown = now
    }

    /// Defaults to 20 seconds: #148 reported ~9s completed openings on iOS 27.0, and plain UIKit alone reproduced
    /// stalled openings past the 5s threshold on iOS 27.2.
    func eventually(
        within limit: Duration? = nil, forOpening: Bool = false, file: StaticString = #filePath, line: UInt = #line,
        _ predicate: () -> Bool
    ) async throws {
        let effectiveLimit = limit ?? .seconds(20)
        let absoluteCap: Duration = .seconds(120)
        let start = ContinuousClock.now
        var last = start
        var longestPause = Duration.zero
        var firedOpeningCap = false
        var firedAbsoluteCap = false
        var hadPendingAtAbsoluteCap = false
        func drainFrozenPendingOpenings() async throws {
            let frozenIDs = PresentationRequests.shared.snapshotPendingOpeningIDs()
            guard !frozenIDs.isEmpty else {
                if PresentationRequests.shared.checkAndFlagOpeningTimeouts() {
                    firedOpeningCap = true
                }
                return
            }
            while true {
                let drainStatus = PresentationRequests.shared.pollFrozenPendingOpenings(frozenIDs)
                if drainStatus.hasTimedOut {
                    firedOpeningCap = true
                }
                if !drainStatus.hasPendingInFrozenSet { break }
                try await Task.sleep(for: .milliseconds(10))
                note()
            }
            if PresentationRequests.shared.checkAndFlagOpeningTimeouts() {
                firedOpeningCap = true
            }
        }
        func wait(until deadline: ContinuousClock.Instant, checkOpeningCap: Bool) async throws -> Bool {
            var fallbackDeadline = deadline
            let absoluteDeadline = start + absoluteCap
            note()
            while !predicate() {
                if checkOpeningCap {
                    let status = PresentationRequests.shared.pollOpeningStatus()
                    if status.hasTimedOut {
                        firedOpeningCap = true
                        try await drainFrozenPendingOpenings()
                        return false
                    }
                    if ContinuousClock.now >= absoluteDeadline {
                        firedAbsoluteCap = true
                        hadPendingAtAbsoluteCap = status.hasPending
                        // Freeze the pending set and let every already-pending opening finish or reach
                        // its present-anchored 30s deadline before returning and entering teardown.
                        try await drainFrozenPendingOpenings()
                        if !firedOpeningCap, predicate() { return true }
                        return false
                    }
                    if status.hasPending {
                        // While an opening is pending, its own present-anchored 30s deadline governs;
                        // refresh the missing-request fallback so any follow-up opening in the same
                        // settles call is not starved once this one completes.
                        fallbackDeadline = max(fallbackDeadline, ContinuousClock.now + effectiveLimit)
                    } else {
                        if let activity = status.lastActivity, activity >= start {
                            // An accepted opening that started and finished between polls also refreshes
                            // the missing-request fallback relative to its last observed activity.
                            fallbackDeadline = max(fallbackDeadline, activity + effectiveLimit)
                        }
                        guard ContinuousClock.now < fallbackDeadline else { return false }
                    }
                } else {
                    guard ContinuousClock.now < deadline else { return false }
                }
                try await Task.sleep(for: .milliseconds(10))
                note()
                longestPause = max(longestPause, ContinuousClock.now - last)
                last = ContinuousClock.now
            }
            if checkOpeningCap {
                if PresentationRequests.shared.checkAndFlagOpeningTimeouts() {
                    firedOpeningCap = true
                    try await drainFrozenPendingOpenings()
                    return false
                }
                // Predicate holds and no opening exceeded its present-anchored 30s deadline.
                return true
            }
            // Not when it was seen only after the end.
            return ContinuousClock.now < deadline
        }
        let checkCap = forOpening && isMeasuringLibraryOpenings
        if try await wait(until: start + effectiveLimit, checkOpeningCap: checkCap) { return }
        let deadlineElapsed = ContinuousClock.now - start
        onOpeningDeadline?(deadlineElapsed)
        let reportedLimit: Duration
        let capNote: String
        if firedOpeningCap {
            reportedLimit = PresentationRequests.openingTimeout
            capNote = firedAbsoluteCap
                ? " (safety 120.00s cap + per-opening 30.00s cap fired)"
                : " (per-opening 30.00s cap fired)"
        } else if firedAbsoluteCap {
            reportedLimit = absoluteCap
            capNote = " (safety 120.00s cap fired)"
        } else {
            reportedLimit = effectiveLimit
            capNote = ""
        }
        let c = deadlineElapsed.components
        let lc = reportedLimit.components
        let elapsedText = String(format: "%.2fs", Double(c.seconds) + Double(c.attoseconds) / 1e18)
        let limitText = String(format: "%.2fs", Double(lc.seconds) + Double(lc.attoseconds) / 1e18)
        let found = "Timed out after \(elapsedText) (limit \(limitText))\(capNote): On screen: \(onScreen), "
            + "arrivals: \(arrivals.map(name)), received: \(probe.received), longest pause \(longestPause)"
        if suppressTimeoutFailure,
           firedOpeningCap
            || hadPendingAtAbsoluteCap
            || PresentationRequests.shared.hasTimedOutOpening
            || PresentationRequests.shared.hasPendingOpening {
            print("[StackedDismissalTests] TIMEOUT \(found)")
            try Task.checkCancellation()
            throw OpeningDeadlineError(elapsed: deadlineElapsed, message: found)
        }
        // Record the missed opening deadline immediately before any optional late-arrival observation.
        XCTFail(found, file: file, line: line)
        if !skipLateArrivalFollowUp {
            try Task.checkCancellation()
            let ended = try await wait(until: ContinuousClock.now + .seconds(20), checkOpeningCap: false)
            let later = ended ? "as expected after \(ContinuousClock.now - start)" : "20 seconds later: \(onScreen)"
            print("[StackedDismissalTests] LATE_FOLLOW_UP \(later)")
        }
        try Task.checkCancellation()
        throw OpeningDeadlineError(elapsed: deadlineElapsed, message: found)
    }
}

/// Every controller that UIKit is asked to present, also one that it refuses or that leaves at once.
@MainActor
final class PresentationRequests {
    enum OpeningOutcome: String {
        case completed
        case timedOut
        case interrupted
        case refused
        case immediatelyDetached
    }

    struct OpeningMeasurement {
        let kind: String
        let title: String
        let duration: Duration
        let outcome: OpeningOutcome
        let isBeingPresented: Bool
        let hasPresenter: Bool
    }

    private final class PendingOpening {
        let id: UInt64
        weak var controller: UIViewController?
        let kind: String
        let title: String
        let started: ContinuousClock.Instant
        let deadline: ContinuousClock.Instant

        init(
            id: UInt64,
            controller: UIViewController,
            kind: String,
            title: String,
            started: ContinuousClock.Instant,
            deadline: ContinuousClock.Instant
        ) {
            self.id = id
            self.controller = controller
            self.kind = kind
            self.title = title
            self.started = started
            self.deadline = deadline
        }
    }

    static let shared = PresentationRequests()
    static let openingTimeout: Duration = .seconds(30)
    var asked: [UIViewController] = []
    var blockPresentations = false
    private(set) var hasTimedOutOpening = false
    var hasPendingOpening: Bool { !pendingOpenings.isEmpty }
    private var isRecording = false
    private var isInstalled = false
    private var isCapturingOpenings = false
    private var isCaptureSuspended = false
    private var nextOpeningID: UInt64 = 0
    private var capturedOpenings: [OpeningMeasurement] = []
    private var pendingOpenings: [PendingOpening] = []
    private var lastOpeningActivity: ContinuousClock.Instant?
    private var pollTask: Task<Void, Never>?

    func beginCapturingOpenings() {
        capturedOpenings = []
        pendingOpenings = []
        lastOpeningActivity = nil
        hasTimedOutOpening = false
        isCapturingOpenings = true
        isCaptureSuspended = false
    }

    func endCapturingOpenings() -> [OpeningMeasurement] {
        flushOpenings(finalizingBeforeTeardown: true)
        pollTask?.cancel()
        pollTask = nil
        let result = capturedOpenings
        capturedOpenings = []
        pendingOpenings = []
        lastOpeningActivity = nil
        hasTimedOutOpening = false
        isCapturingOpenings = false
        isCaptureSuspended = false
        return result
    }

    /// Returns the monotonic IDs of openings currently pending after flushing.
    /// New openings started during a drain keep being tracked; only this snapshot delays teardown.
    func snapshotPendingOpeningIDs() -> Set<UInt64> {
        flushOpenings(finalizingBeforeTeardown: false)
        return Set(pendingOpenings.map(\.id))
    }

    func pollFrozenPendingOpenings(
        _ frozenIDs: Set<UInt64>
    ) -> (hasTimedOut: Bool, hasPendingInFrozenSet: Bool) {
        flushOpenings(finalizingBeforeTeardown: false)
        let stillPending = pendingOpenings.contains { frozenIDs.contains($0.id) }
        return (hasTimedOutOpening, stillPending)
    }

    /// Finalizes all still-pending openings and suspends measurement capture before teardown mutates UIKit state.
    func finalizeBeforeTeardown() {
        flushOpenings(finalizingBeforeTeardown: true)
        isCaptureSuspended = true
        pollTask?.cancel()
        pollTask = nil
    }

    @discardableResult
    func checkAndFlagOpeningTimeouts() -> Bool {
        flushOpenings(finalizingBeforeTeardown: false)
        return hasTimedOutOpening
    }

    func pollOpeningStatus() -> (hasTimedOut: Bool, hasPending: Bool, lastActivity: ContinuousClock.Instant?) {
        flushOpenings(finalizingBeforeTeardown: false)
        return (hasTimedOutOpening, !pendingOpenings.isEmpty, lastOpeningActivity)
    }

    /// Puts a method in front of UIKit's own, once for all tests of this process.
    func record() {
        asked = []
        hasTimedOutOpening = false
        isRecording = true
        isCaptureSuspended = false
        if isCapturingOpenings, pollTask == nil {
            pollTask = Task { @MainActor [weak self] in
                while let self, self.isRecording, self.isCapturingOpenings, !self.isCaptureSuspended, !Task.isCancelled {
                    self.flushOpenings(finalizingBeforeTeardown: false)
                    try? await Task.sleep(for: .milliseconds(10))
                }
            }
        }
        guard !isInstalled else { return }
        isInstalled = true
        guard
            let original = class_getInstanceMethod(UIViewController.self, #selector(UIViewController.present(_:animated:completion:))),
            let recording = class_getInstanceMethod(UIViewController.self, #selector(UIViewController.recordAndPresent(_:animated:completion:)))
        else { return XCTFail("UIKit's method is not there") }
        method_exchangeImplementations(original, recording)
    }

    /// Later tests of this process are not recorded, and what these presented can go.
    func stop() {
        flushOpenings(finalizingBeforeTeardown: true)
        pollTask?.cancel()
        pollTask = nil
        pendingOpenings = []
        lastOpeningActivity = nil
        asked = []
        blockPresentations = false
        isRecording = false
        isCaptureSuspended = true
    }

    func note(_ controller: UIViewController) {
        if isRecording { asked.append(controller) }
    }

    func trackOpening(_ controller: UIViewController, started: ContinuousClock.Instant) {
        guard isRecording, isCapturingOpenings, !isCaptureSuspended else { return }
        flushOpenings(finalizingBeforeTeardown: false)
        let kind: String
        if controller is UIAlertController {
            kind = "alert"
        } else if controller.modalPresentationStyle == .overFullScreen
            || controller.modalPresentationStyle == .fullScreen {
            kind = "fullScreen"
        } else {
            kind = "pageSheet"
        }
        let title = (controller as? UIAlertController)?.title ?? controller.title ?? String(describing: type(of: controller))
        let isBeingPresented = controller.isBeingPresented
        let hasPresenter = controller.presentingViewController != nil
        let now = ContinuousClock.now
        if !isBeingPresented && !hasPresenter {
            capturedOpenings.append(
                OpeningMeasurement(
                    kind: kind,
                    title: title,
                    duration: now - started,
                    outcome: .refused,
                    isBeingPresented: isBeingPresented,
                    hasPresenter: hasPresenter
                )
            )
            return
        }
        lastOpeningActivity = now
        if !isBeingPresented {
            let outcome: OpeningOutcome
            if now >= started + Self.openingTimeout {
                hasTimedOutOpening = true
                outcome = .timedOut
            } else {
                outcome = .completed
            }
            capturedOpenings.append(
                OpeningMeasurement(
                    kind: kind,
                    title: title,
                    duration: now - started,
                    outcome: outcome,
                    isBeingPresented: isBeingPresented,
                    hasPresenter: hasPresenter
                )
            )
            return
        }
        nextOpeningID &+= 1
        pendingOpenings.append(
            PendingOpening(
                id: nextOpeningID,
                controller: controller,
                kind: kind,
                title: title,
                started: started,
                deadline: started + Self.openingTimeout
            )
        )
    }

    private func flushOpenings(finalizingBeforeTeardown: Bool) {
        guard isCapturingOpenings, !isCaptureSuspended else {
            pendingOpenings = []
            return
        }
        let now = ContinuousClock.now
        var stillPending: [PendingOpening] = []
        for entry in pendingOpenings {
            guard let controller = entry.controller else {
                let outcome: OpeningOutcome
                if now >= entry.deadline {
                    hasTimedOutOpening = true
                    outcome = .timedOut
                } else {
                    outcome = .immediatelyDetached
                }
                lastOpeningActivity = now
                capturedOpenings.append(
                    OpeningMeasurement(
                        kind: entry.kind,
                        title: entry.title,
                        duration: now - entry.started,
                        outcome: outcome,
                        isBeingPresented: false,
                        hasPresenter: false
                    )
                )
                continue
            }
            let isBeingPresented = controller.isBeingPresented
            let hasPresenter = controller.presentingViewController != nil
            if isBeingPresented {
                if now >= entry.deadline {
                    hasTimedOutOpening = true
                    lastOpeningActivity = now
                    capturedOpenings.append(
                        OpeningMeasurement(
                            kind: entry.kind,
                            title: entry.title,
                            duration: now - entry.started,
                            outcome: .timedOut,
                            isBeingPresented: true,
                            hasPresenter: hasPresenter
                        )
                    )
                } else if finalizingBeforeTeardown {
                    lastOpeningActivity = now
                    capturedOpenings.append(
                        OpeningMeasurement(
                            kind: entry.kind,
                            title: entry.title,
                            duration: now - entry.started,
                            outcome: .interrupted,
                            isBeingPresented: true,
                            hasPresenter: hasPresenter
                        )
                    )
                } else {
                    stillPending.append(entry)
                }
            } else {
                let outcome: OpeningOutcome
                if now >= entry.deadline {
                    hasTimedOutOpening = true
                    outcome = .timedOut
                } else if !hasPresenter && controller.viewIfLoaded?.window == nil {
                    outcome = .immediatelyDetached
                } else {
                    outcome = .completed
                }
                lastOpeningActivity = now
                capturedOpenings.append(
                    OpeningMeasurement(
                        kind: entry.kind,
                        title: entry.title,
                        duration: now - entry.started,
                        outcome: outcome,
                        isBeingPresented: false,
                        hasPresenter: hasPresenter
                    )
                )
            }
        }
        pendingOpenings = stillPending
    }
}

/// Makes UIKit late to detach what was over a controller that has left the screen.
@MainActor
private final class SlowDetachment {
    static let shared = SlowDetachment()
    private var delay: Duration?
    /// Those that UIKit has detached meanwhile.
    private(set) var count = 0
    private var attached: [ObjectIdentifier: (presenter: UIViewController, end: ContinuousClock.Instant?)] = [:]
    private var isInstalled = false

    func start(_ delay: Duration) {
        (self.delay, count, attached) = (delay, 0, [:])
        guard !isInstalled else { return }
        isInstalled = true
        guard
            let original = class_getInstanceMethod(UIViewController.self, #selector(getter: UIViewController.presentingViewController)),
            let slow = class_getInstanceMethod(UIViewController.self, #selector(getter: UIViewController.slowPresenter))
        else { return XCTFail("UIKit's getter is not there") }
        method_exchangeImplementations(original, slow)
    }

    func stop() { (delay, attached) = (nil, [:]) }

    /// What is over an alert, and all over that, names its presenter for the delay after UIKit has detached it.
    func presenter(of controller: UIViewController, now presenter: UIViewController?) -> UIViewController? {
        guard let delay else { return presenter }
        let id = ObjectIdentifier(controller)
        if let presenter {
            let isOverAlert = presenter is UIAlertController || attached[ObjectIdentifier(presenter)] != nil
            attached[id] = isOverAlert ? (presenter, nil) : nil
            return presenter
        }
        guard let last = attached[id] else { return nil }
        if last.end == nil { count += 1 }
        let end = last.end ?? ContinuousClock.now + delay
        attached[id] = ContinuousClock.now < end ? (last.presenter, end) : nil
        return attached[id]?.presenter
    }
}

private extension UIViewController {
    @objc dynamic var slowPresenter: UIViewController? {
        SlowDetachment.shared.presenter(of: self, now: slowPresenter) // UIKit's own, once exchanged.
    }

    @objc func recordAndPresent(_ controller: UIViewController, animated: Bool, completion: (() -> Void)?) {
        PresentationRequests.shared.note(controller)
        if PresentationRequests.shared.blockPresentations { return }
        let started = ContinuousClock.now
        recordAndPresent(controller, animated: animated, completion: completion) // UIKit's own, once exchanged.
        PresentationRequests.shared.trackOpening(controller, started: started)
    }
}

private final class AppearingController: UIViewController {
    private(set) var hasAppeared = false

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        hasAppeared = true
    }
}
