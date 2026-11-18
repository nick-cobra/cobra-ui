import SwiftUI
import UIKit

/// Retains caller-supplied native content for one SwiftUI representable lifetime.
/// Visibility changes do not finish the lifetime; actual dismantling does.
@MainActor
public struct CobraControllerHost: UIViewControllerRepresentable {
    let factory: () -> UIViewController
    let onMount: ((UUID) -> Void)?
    /// SwiftUI does not dismantle the controller when a native
    /// destination is pushed or when a different TabView item becomes visible, but it does dismantle it
    /// when the containing shell actually unmounts.
    let onDismantle: ((UUID) -> Void)?

    public init(
        factory: @escaping () -> UIViewController,
        onMount: ((UUID) -> Void)? = nil,
        onDismantle: ((UUID) -> Void)? = nil
    ) {
        self.factory = factory
        self.onMount = onMount
        self.onDismantle = onDismantle
    }

    public final class Coordinator {
        public let hostLifetime = UUID()
        var onMount: ((UUID) -> Void)?
        var onDismantle: ((UUID) -> Void)?

        init(onMount: ((UUID) -> Void)?, onDismantle: ((UUID) -> Void)?) {
            self.onMount = onMount
            self.onDismantle = onDismantle
        }
    }

    public func makeCoordinator() -> Coordinator {
        Coordinator(onMount: onMount, onDismantle: onDismantle)
    }

    public func makeUIViewController(context: Context) -> UIViewController {
        context.coordinator.onMount?(context.coordinator.hostLifetime)
        return factory()
    }

    public func updateUIViewController(_ uiViewController: UIViewController, context: Context) {
        // Keep the latest route-lifetime closure. The coordinator outlives SwiftUI's transient value
        // structs and invokes this only during actual representable dismantling.
        context.coordinator.onDismantle = onDismantle
    }

    public static func dismantleUIViewController(_ uiViewController: UIViewController, coordinator: Coordinator) {
        coordinator.onDismantle?(coordinator.hostLifetime)
    }
}
