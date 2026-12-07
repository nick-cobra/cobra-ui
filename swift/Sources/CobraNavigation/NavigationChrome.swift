import SwiftUI

/// Native title, bar visibility and a caller-supplied background in the excluded bar strip.
public struct CobraNavigationChrome<BarBackground: View>: ViewModifier {
    private let title: String
    private let subtitle: String?
    private let visible: Bool
    private let barBackground: (CGSize) -> BarBackground

    public init(title: String, subtitle: String?, visible: Bool,
                @ViewBuilder barBackground: @escaping (CGSize) -> BarBackground) {
        self.title = title
        self.subtitle = subtitle
        self.visible = visible
        self.barBackground = barBackground
    }

    public func body(content: Content) -> some View {
        content.background {
            GeometryReader { geometry in
                let barHeight = max(0, geometry.frame(in: .global).minY)
                if visible && barHeight > 0 {
                    barBackground(geometry.size)
                        .frame(width: geometry.size.width, height: barHeight)
                        .offset(y: -barHeight)
                }
            }
            // The caller derives its gradient radius from this height, so it must be the whole area the page
            // covers: excluding the bottom inset made a mirrored radius fraction shorter than the page's own.
            .ignoresSafeArea(.container, edges: [.horizontal, .bottom])
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
        .navigationTitle(title)
        .modifier(CobraNavigationSubtitle(subtitle: subtitle))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(visible ? .visible : .hidden, for: .navigationBar)
        .toolbarBackground(.hidden, for: .navigationBar)
    }
}

private struct CobraNavigationSubtitle: ViewModifier {
    let subtitle: String?
    @ViewBuilder func body(content: Content) -> some View {
        if #available(iOS 26.0, *) { content.navigationSubtitle(subtitle ?? "") }
        else { content }
    }
}

/// Retains the label's layout width while its caller's command is busy.
public struct CobraPrimaryToolbarButton: View {
    private let label: String
    private let enabled: Bool
    private let busy: Bool
    private let busyValue: String
    private let accessibilityIdentifier: String
    private let action: () -> Void

    public init(label: String, enabled: Bool, busy: Bool, busyValue: String,
                accessibilityIdentifier: String, action: @escaping () -> Void) {
        self.label = label
        self.enabled = enabled
        self.busy = busy
        self.busyValue = busyValue
        self.accessibilityIdentifier = accessibilityIdentifier
        self.action = action
    }

    @ViewBuilder public var body: some View {
        if #available(iOS 26.0, *) { button.buttonStyle(.glassProminent) }
        else { button }
    }

    private var button: some View {
        Button(action: action) {
            ZStack {
                Text(label).opacity(busy ? 0 : 1)
                if busy { ProgressView() }
            }
        }
        .disabled(!enabled || busy)
        .accessibilityLabel(label)
        .accessibilityValue(busy ? busyValue : "")
        .accessibilityIdentifier(accessibilityIdentifier)
    }
}
