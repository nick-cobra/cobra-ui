import SwiftUI

/// Paint through container strips while the embedded content reads its own window insets.
@ViewBuilder
public func CobraPageCanvas<Content: View>(_ content: Content) -> some View {
    content.ignoresSafeArea(.container, edges: .all)
}

@ViewBuilder
public func CobraBootstrapPageCanvas<Content: View>(_ content: Content) -> some View {
    content.ignoresSafeArea(.container, edges: [.top, .horizontal])
}

@ViewBuilder
public func CobraDetailPageCanvas<Content: View>(
    _ content: Content,
    navigationBarVisible: Bool
) -> some View {
    content.ignoresSafeArea(.container, edges: navigationBarVisible ? [.bottom, .horizontal] : .all)
}

@ViewBuilder
public func CobraTabContent<Content: View>(_ content: Content, barVisible: Bool) -> some View {
    if #available(iOS 26.0, *) {
        CobraPageCanvas(content)
            // Compose content inside a tab owns its IME padding; SwiftUI must not shrink the tab host first.
            .ignoresSafeArea(.keyboard)
            .toolbar(barVisible ? .visible : .hidden, for: .tabBar)
    } else {
        CobraPageCanvas(content)
            .ignoresSafeArea(.keyboard)
            .toolbar(barVisible ? .visible : .hidden, for: .tabBar)
            .toolbarBackground(barVisible ? .visible : .automatic, for: .tabBar)
    }
}
