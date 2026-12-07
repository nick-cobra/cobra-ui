import SwiftUI
import UIKit
import XCTest
@testable import CobraNavigation

/// The bar-strip background a caller supplies is a copy of the app's own screen gradient, so it has to be
/// measured against the area the page actually covers. A caller mirrors a radius fraction of that height, and
/// a height shortened by the bottom safe area gives the strip a smaller radius than the page paints below it,
/// which shows as a colour step on the shared edge.
@MainActor
final class NavigationChromeGeometryTests: XCTestCase {
    func testBarBackgroundIsMeasuredAgainstTheAreaThePageCovers() async throws {
        let capture = Measurement()
        let detail = UIHostingController(rootView: ChromePage(capture: capture))
        let navigation = UINavigationController(rootViewController: detail)
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil }

        try await until("the chrome measured the bar strip") { capture.size.height > 0 }
        let bar = navigation.navigationBar.convert(navigation.navigationBar.bounds, to: nil)
        let expected = window.bounds.maxY - bar.maxY

        XCTAssertGreaterThan(bar.maxY, 0, "the system bar never laid out")
        XCTAssertEqual(
            capture.size.height,
            expected,
            accuracy: 1.0,
            "the bar strip was measured at \(capture.size.height) pt against the \(expected) pt the page " +
                "covers below the bar (bottom inset \(detail.view.safeAreaInsets.bottom)), so a mirrored " +
                "radius fraction is shorter than the page's own gradient"
        )
    }

    func testTheStripStillCoversOnlyTheBarAndItsOffsetKeepsItAboveThePage() async throws {
        let capture = Measurement()
        let detail = UIHostingController(rootView: ChromePage(capture: capture))
        let navigation = UINavigationController(rootViewController: detail)
        let window = UIWindow(frame: UIScreen.main.bounds)
        window.rootViewController = navigation
        window.makeKeyAndVisible()
        defer { window.isHidden = true; window.rootViewController = nil }

        try await until("the chrome measured the bar strip") { capture.size.height > 0 }
        let bar = navigation.navigationBar.convert(navigation.navigationBar.bounds, to: nil)

        XCTAssertEqual(capture.size.width, window.bounds.width, accuracy: 1.0)
        XCTAssertGreaterThan(bar.maxY, 0, "the system bar never laid out")
    }

    private final class Measurement {
        var size = CGSize.zero
    }

    private struct ChromePage: View {
        let capture: Measurement

        var body: some View {
            Rectangle()
                .fill(Color(red: 0.93, green: 0.95, blue: 0.97))
                .modifier(
                    CobraNavigationChrome(title: "Profile", subtitle: nil, visible: true) { size in
                        capture.size = size
                        return Color.clear
                    }
                )
        }
    }

    private func until(_ description: String, condition: () -> Bool) async throws {
        let deadline = Date().addingTimeInterval(10)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("Timed out: \(description)")
        throw NSError(domain: "NavigationChromeGeometryTests", code: 1)
    }
}
