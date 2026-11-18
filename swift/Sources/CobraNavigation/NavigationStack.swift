import SwiftUI

/// SwiftUI owns the actual path; the caller supplies its route values and destination content.
public struct CobraNavigationStack<Content: View>: View {
    @Binding private var path: NavigationPath
    private let content: Content

    public init(path: Binding<NavigationPath>, @ViewBuilder content: () -> Content) {
        self._path = path
        self.content = content()
    }

    public var body: some View {
        NavigationStack(path: $path) { content }
    }
}
