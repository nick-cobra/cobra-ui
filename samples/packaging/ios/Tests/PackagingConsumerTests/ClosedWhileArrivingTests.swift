import UIKit
import XCTest

/// Closes a step sheet that is still sliding in, and opens something else in the same change of state.
extension StackedDismissalTests {
    func testASheetOpenedAsAnArrivingStepSheetClosesIsPresentedOnce() async throws {
        for upper in ["Over", "Sheet"] {
            try await opens(upper, received: ["dismissed Steps"]) { self.probe.open = [upper] }
        }
    }

    func testASheetOpenedAsAnArrivingStepSheetLeavesCompositionIsPresentedOnce() async throws {
        for upper in ["Over", "Sheet"] {
            try await opens(upper, received: []) {
                self.probe.stepsAreComposed = false
                self.probe.open = [upper]
            }
        }
    }

    func testAnAlertOpenedAsAnArrivingStepSheetClosesIsPresentedOnce() async throws {
        try await opens("Upper", received: ["dismissed Steps"]) { self.probe.open = ["Upper"] }
    }

    private func opens(_ upper: String, received: [String], change: () -> Void) async throws {
        for screens in [[["Steps", upper]], [[upper, "Steps"]], [["Steps"], [upper]]] {
            try await mount(screens)
            probe.open = ["Steps"]
            try await eventually { self.presented.map(self.name) == ["Steps"] && self.presented[0].isBeingPresented }
            change()
            try await settles([upper])
            XCTAssertEqual(arrivals.map(name), ["Steps", upper], "\(screens)")
            XCTAssertEqual(seen.map(name), ["Steps", upper], "\(screens)")
            XCTAssertEqual(probe.received, received, "\(screens)")
        }
    }
}
